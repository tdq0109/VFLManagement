package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.checkin.CheckInQuayViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.access.CheckInQuayService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Check-in tại quầy (đợt D) trên schema thật — kịch bản chạy thử bước 6: hội viên vào cửa (tìm SĐT /
 * quét mã), gói đang bảo lưu và gói sai CLB bị từ chối có lý do và lượt từ chối được lưu, Quản lý cho
 * vào ngoại lệ có lý do. Cùng CHK-10 / PTB-06: khách chỉ có gói PT vào được trong khung giờ của buổi.
 */
@RequiresTestDatabase
@DisplayName("Check-in tại quầy: tìm khách, quyền vào cửa CHK-02, lượt vào / từ chối / ngoại lệ, lịch PT")
class CheckInQuayIT {

    private static final long TENANT = 971L;
    private static final long BRANCH1 = TENANT * 100 + 1;
    /** Mật khẩu thử của tài khoản admin-971 / staff-971 — chỉ trong DB test. */
    private static final String MAT_KHAU = "Quay-971-thu";

    @Autowired private TenantFixtures tenants;
    @Autowired private CheckInQuayService quay;
    @Autowired private vn.vfl.crm.service.access.MaQrVaoCuaService maQr;
    @Autowired private org.springframework.security.crypto.password.PasswordEncoder encoder;
    @Autowired private org.springframework.data.redis.core.StringRedisTemplate redis;

    private CustomerScopeFixtures world;
    private long userId;
    private long b1;
    private long b2;
    private long dichVu;
    private long pv;
    private int soDon;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        xoaDemNhapSai();
        don();
        world.seedWorld(TENANT, "t971");
        world.grantAllPermissions(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        userId = world.userId(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        b1 = world.branch1(TENANT);
        b2 = world.branch2(TENANT);
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            // Lễ tân: chỉ CHECKIN_PERFORM (vai trò STAFF của bộ dựng), không có CHECKIN_OVERRIDE.
            st.executeUpdate("INSERT INTO app_role_permissions (tenant_id, role_id, permission_id) SELECT " + TENANT
                    + ", " + world.roleId(TENANT, CustomerScopeFixtures.ROLE_STAFF)
                    + ", p.id FROM permissions p WHERE p.code = 'CHECKIN_PERFORM' ON CONFLICT DO NOTHING");
            // Quản lý (admin-971) và lễ tân (staff-971) có mật khẩu để duyệt ngoại lệ tại quầy.
            st.executeUpdate("UPDATE users SET password_hash = '" + encoder.encode(MAT_KHAU) + "' WHERE tenant_id = "
                    + TENANT + " AND login IN ('admin-971', 'staff-971')");
            nguCanh(st);
            dichVu = mot(st, "INSERT INTO service_types (tenant_id, code, name, is_active, created_at, updated_at)"
                    + " VALUES (" + TENANT + ", 'GYM971', 'Gym', true, now(), now()) RETURNING id");
            long sp = mot(st, "INSERT INTO products (tenant_id, code, name, product_type, revenue_category)"
                    + " VALUES (" + TENANT + ", 'SP-CK', 'Gym 12 tháng', 'membership', 'MBS') RETURNING id");
            pv = mot(st, "INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from,"
                    + " list_price_gross, tax_rate, duration_months, duration_days) VALUES (" + TENANT + ", " + sp
                    + ", 1, now() - interval '400 day', 1000000, 0, 12, 0) RETURNING id");
        }
        leTan();
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        xoaDemNhapSai();
        don();
        clubTimezone("Asia/Ho_Chi_Minh");
    }

    @Test
    @DisplayName("CHK-01: tìm theo SĐT ra nhiều người, theo mã khách ra đúng một; quét mã lạ ghi CUSTOMER_NOT_FOUND")
    void timKhach() throws Exception {
        long a = khach("Nguyễn Văn A", "0909971001");
        khach("Trần Thị B", "0909971002");
        String maA = chuoi("SELECT customer_code FROM customers WHERE id = " + a);

        assertThat(quay.tim("0909971", b1, false).khach()).hasSize(2);
        CheckInQuayViews.KetQuaTim theoMa = quay.tim(maA.toLowerCase(), b1, false);
        assertThat(theoMa.khach()).singleElement().satisfies(k -> {
            assertThat(k.id()).isEqualTo(String.valueOf(a));
            assertThat(k.sdt()).as("SĐT che một phần").isEqualTo("090*****01");
        });

        CheckInQuayViews.KetQuaTim khong = quay.tim("QR-KHONG-CO-971", b1, true);
        assertThat(khong.khach()).isEmpty();
        assertThat(khong.maLyDo()).isEqualTo("CUSTOMER_NOT_FOUND");
        assertThat(so("SELECT count(*) FROM access_attempts WHERE tenant_id = " + TENANT
                + " AND result = 'denied' AND reason_code = 'CUSTOMER_NOT_FOUND' AND customer_id IS NULL")).isEqualTo(1);
    }

    @Test
    @DisplayName("gói thời hạn: vào được, hồ sơ hiện gói / hạn / CLB; quét lại trong 30 phút báo DUPLICATE_CHECKIN")
    void goiThoiHanVaQuetTrung() throws Exception {
        long a = khach("Khách Gym", "0909971101");
        goi(a, b1, "active", "now() + interval '100 day'", null);

        CheckInQuayViews.HoSo hs = quay.hoSo(a, b1);
        assertThat(hs.goi()).singleElement().satisfies(g -> {
            assertThat(g.clb()).containsExactly("Branch 1");
            assertThat(g.hetHan()).isNotNull();
        });
        assertThat(hs.quyen()).singleElement().satisfies(q -> {
            assertThat(q.loai()).isEqualTo("goi-thoi-han");
            assertThat(q.hopLe()).isTrue();
            assertThat(q.truLuot()).isFalse();
        });
        assertThat(hs.quyenDeXuat()).isEqualTo(hs.quyen().getFirst().khoa());

        CheckInQuayViews.KetQua kq = quay.vaoCua(new CheckInQuayViews.VaoCua(String.valueOf(a), String.valueOf(b1), null, null));
        assertThat(kq.ketQua()).isEqualTo("cho-vao");
        assertThat(kq.luot().kieu()).isEqualTo("package");
        assertThat(kq.truLuot()).isZero();

        CheckInQuayViews.KetQua lai = quay.vaoCua(new CheckInQuayViews.VaoCua(String.valueOf(a), String.valueOf(b1), null, null));
        assertThat(lai.ketQua()).isEqualTo("trung");
        assertThat(lai.maLyDo()).isEqualTo("DUPLICATE_CHECKIN");
        assertThat(so("SELECT count(*) FROM access_visits WHERE tenant_id = " + TENANT + " AND customer_id = " + a))
                .as("AC-051: không tạo lượt mới").isEqualTo(1);
        assertThat(so("SELECT count(*) FROM access_attempts WHERE tenant_id = " + TENANT + " AND customer_id = " + a
                + " AND result = 'allowed' AND access_visit_id IS NOT NULL")).isEqualTo(1);
        assertThat(quay.hoSo(a, b1).ganDay()).extracting(CheckInQuayViews.Luot::loai).containsExactly("vao");
    }

    @Test
    @DisplayName("BR-79/80: có cả gói thời hạn và gói lượt → dùng gói thời hạn; gói lượt trừ 1 lượt mỗi ngày mỗi CLB")
    void goiLuotTruMotLanMoiNgay() throws Exception {
        clubTimeNearNoon();
        long a = khach("Khách hai gói", "0909971201");
        long[] luot = goi(a, b1, "active", "now() + interval '30 day'", 10);
        long[] thoiHan = goi(a, b1, "active", "now() + interval '300 day'", null);

        CheckInQuayViews.HoSo hs = quay.hoSo(a, b1);
        assertThat(hs.quyenDeXuat()).as("không tính lượt trước để không trừ lượt oan").isEqualTo("goi:" + thoiHan[3]);

        // Lễ tân đổi sang gói lượt: trừ 1.
        CheckInQuayViews.KetQua kq = quay.vaoCua(new CheckInQuayViews.VaoCua(String.valueOf(a), String.valueOf(b1),
                "goi:" + luot[3], "ck971-1"));
        assertThat(kq.ketQua()).isEqualTo("cho-vao");
        assertThat(kq.truLuot()).isEqualTo(1);
        assertThat(kq.conLai()).isEqualTo(9);
        // Bấm lại cùng idempotencyKey: trả đúng lượt cũ.
        CheckInQuayViews.KetQua bamLai = quay.vaoCua(new CheckInQuayViews.VaoCua(String.valueOf(a), String.valueOf(b1),
                "goi:" + luot[3], "ck971-1"));
        assertThat(bamLai.luot().id()).isEqualTo(kq.luot().id());

        // Ra ngoài, 40 phút sau quay lại cùng ngày: lượt mới, không trừ thêm.
        lui(a, 40);
        CheckInQuayViews.KetQua vaoLai = quay.vaoCua(new CheckInQuayViews.VaoCua(String.valueOf(a), String.valueOf(b1),
                "goi:" + luot[3], null));
        assertThat(vaoLai.ketQua()).isEqualTo("cho-vao");
        assertThat(vaoLai.truLuot()).isZero();
        assertThat(so("SELECT count(*) FROM usage_ledger WHERE tenant_id = " + TENANT + " AND entitlement_id = "
                + luot[3] + " AND entry_type = 'consume'")).isEqualTo(1);
        assertThat(so("SELECT count(*) FROM access_visits WHERE tenant_id = " + TENANT + " AND customer_id = " + a
                + " AND checked_out_at IS NULL")).as("lượt trước đóng auto — một lượt mở mỗi CLB").isEqualTo(1);
    }

    @Test
    @DisplayName("CHK-06: bảo lưu / sai CLB / chưa kích hoạt / hết hạn / nợ quá hạn / bị chặn → từ chối có mã, lưu lượt từ chối")
    void tuChoiCoMaLyDo() throws Exception {
        long frozen = khach("Bảo lưu", "0909971301");
        goi(frozen, b1, "frozen", "now() + interval '100 day'", null);
        long saiClb = khach("Sai CLB", "0909971302");
        goi(saiClb, b2, "active", "now() + interval '100 day'", null);
        long choKichHoat = khach("Chờ kích hoạt", "0909971303");
        goi(choKichHoat, b1, "pending", null, null);
        long hetHan = khach("Hết hạn", "0909971304");
        goi(hetHan, b1, "active", "now() - interval '2 day'", null);
        long no = khach("Nợ", "0909971305");
        long[] goiNo = goi(no, b1, "active", "now() + interval '100 day'", null);
        long chan = khach("Bị chặn", "0909971306");
        goi(chan, b1, "active", "now() + interval '100 day'", null);
        long trang = khach("Không gói", "0909971307");
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            st.executeUpdate("INSERT INTO payment_installments (tenant_id, order_id, sequence_no, installment_type,"
                    + " due_at, amount_due) VALUES (" + TENANT + ", " + goiNo[0] + ", 1, 'installment',"
                    + " now() - interval '10 day', 500000)");
            st.executeUpdate("INSERT INTO members (tenant_id, customer_id, member_code, home_branch_id, joined_at,"
                    + " status) VALUES (" + TENANT + ", " + chan + ", 'HV971CHAN', " + b1 + ", now(), 'blocked')");
        }

        assertThat(tuChoi(frozen)).isEqualTo("PACKAGE_FROZEN");
        assertThat(tuChoi(saiClb)).isEqualTo("WRONG_CLUB");
        assertThat(tuChoi(choKichHoat)).isEqualTo("PACKAGE_NOT_ACTIVATED");
        assertThat(tuChoi(hetHan)).isEqualTo("PACKAGE_EXPIRED");
        /* 03/11: kỳ trả góp quá hạn chỉ cảnh báo — quyền vẫn hợp lệ, kèm cảnh báo cho lễ tân. */
        CheckInQuayViews.HoSo hsNo = quay.hoSo(no, b1);
        assertThat(hsNo.quyenDeXuat()).isNotNull();
        assertThat(hsNo.quyen()).anySatisfy(q -> {
            assertThat(q.hopLe()).isTrue();
            assertThat(q.canhBao()).contains("quá hạn");
        });
        assertThat(tuChoi(chan)).isEqualTo("ACCESS_RESTRICTED");
        assertThat(tuChoi(trang)).isEqualTo("NO_VALID_ENTITLEMENT");

        assertThat(so("SELECT count(*) FROM access_visits WHERE tenant_id = " + TENANT)).as("từ chối không tạo lượt vào")
                .isZero();
        assertThat(so("SELECT count(*) FROM access_attempts WHERE tenant_id = " + TENANT + " AND result = 'denied'"
                + " AND customer_id IS NOT NULL AND reason_detail IS NOT NULL")).as("6 lượt từ chối (nợ quá hạn nay chỉ cảnh báo)")
                .isEqualTo(6);
        // AC-052: lượt bị từ chối hiện ở lịch sử khách.
        assertThat(quay.hoSo(frozen, b1).ganDay()).singleElement().satisfies(l -> {
            assertThat(l.loai()).isEqualTo("tu-choi");
            assertThat(l.maLyDo()).isEqualTo("PACKAGE_FROZEN");
        });
    }

    @Test
    @DisplayName("CHK-07: lễ tân đề nghị, Quản lý duyệt tại quầy bằng tài khoản + mật khẩu; AC-053; lý do bắt buộc; không trừ lượt")
    void ngoaiLe() throws Exception {
        long a = khach("Quên gia hạn", "0909971401");
        goi(a, b1, "active", "now() - interval '1 day'", 10);
        assertThat(tuChoi(a)).isEqualTo("PACKAGE_EXPIRED");
        long leTanId = world.userId(TENANT, CustomerScopeFixtures.ROLE_STAFF);
        String lyDo = "Khách đã chuyển khoản gia hạn, chờ đối soát";

        // AC-053: tài khoản lễ tân (đúng mật khẩu) không có CHECKIN_OVERRIDE → PERMISSION_DENIED.
        assertThat(maLoi(() -> quay.ngoaiLe(ngoaiLe(a, lyDo, "staff-971", MAT_KHAU)))).isEqualTo("PERMISSION_DENIED");
        // Sai mật khẩu quản lý → PERMISSION_DENIED, không nói rõ sai gì.
        assertThat(maLoi(() -> quay.ngoaiLe(ngoaiLe(a, lyDo, "admin-971", "sai")))).isEqualTo("PERMISSION_DENIED");
        assertThat(maLoi(() -> quay.ngoaiLe(ngoaiLe(a, "  ", "admin-971", MAT_KHAU)))).isEqualTo("REASON_REQUIRED");
        assertThat(maLoi(() -> quay.ngoaiLe(ngoaiLe(a, lyDo, "admin-971", "")))).isEqualTo("APPROVER_REQUIRED");

        CheckInQuayViews.KetQua kq = quay.ngoaiLe(ngoaiLe(a, lyDo, "admin-971", MAT_KHAU));
        assertThat(kq.ketQua()).isEqualTo("cho-vao");
        assertThat(kq.luot().kieu()).isEqualTo("exception");
        assertThat(kq.luot().ghiChu()).isEqualTo(lyDo);
        assertThat(kq.truLuot()).isZero();
        assertThat(((TenantUserPrincipal) SecurityContextHolder.getContext().getAuthentication().getPrincipal())
                .getUserId()).as("phiên lễ tân không đổi").isEqualTo(leTanId);
        assertThat(so("SELECT count(*) FROM access_visits WHERE tenant_id = " + TENANT + " AND visit_kind = 'exception'"
                + " AND units_deducted = 0 AND override_by = " + userId + " AND checkin_by = " + leTanId
                + " AND denied_attempt_id IS NOT NULL")).as("người duyệt = quản lý, người thao tác = lễ tân").isEqualTo(1);
        assertThat(so("SELECT count(*) FROM usage_ledger WHERE tenant_id = " + TENANT + " AND entry_type = 'consume'"))
                .isZero();
        assertThat(so("SELECT count(*) FROM audit_logs WHERE tenant_id = " + TENANT
                + " AND action = 'CHECKIN_OVERRIDE' AND actor_user_id = " + leTanId
                + " AND (after_data ->> 'duyetBoi')::bigint = " + userId)).isEqualTo(1);
        assertThat(so("SELECT count(*) FROM audit_logs WHERE tenant_id = " + TENANT
                + " AND (coalesce(after_data::text, '') LIKE '%" + MAT_KHAU + "%'"
                + " OR coalesce(before_data::text, '') LIKE '%" + MAT_KHAU + "%')")).as("mật khẩu không vào audit").isZero();
        assertThat(quay.luotTrongNgay(b1, null, "ngoai-le", null, null).items()).singleElement()
                .satisfies(l -> assertThat(l.khachId()).isEqualTo(String.valueOf(a)));
        var ngay = quay.luotTrongNgay(b1, null, null, null, null);
        assertThat(ngay.items()).extracting(CheckInQuayViews.Luot::loai).containsExactly("vao", "tu-choi");
        assertThat(ngay.total()).isEqualTo(2);
        assertThat(ngay.soVao()).isEqualTo(1);
        assertThat(ngay.soTuChoi()).isEqualTo(1);
        // Đợt 8b — trang 2 cỡ 1 là lượt cũ hơn; số tóm tắt vẫn tính cả ngày.
        var trang2 = quay.luotTrongNgay(b1, null, null, 2, 1);
        assertThat(trang2.items()).extracting(CheckInQuayViews.Luot::loai).containsExactly("tu-choi");
        assertThat(trang2.totalPages()).isEqualTo(2);
        assertThat(quay.luotTrongNgay(b1, null, "vao", null, null).soTuChoi()).isEqualTo(1);

        // Không có lượt bị từ chối gần đây → không cho vào ngoại lệ.
        long b = khach("Chưa bị từ chối", "0909971402");
        assertThat(maLoi(() -> quay.ngoaiLe(ngoaiLe(b, "Thử", "admin-971", MAT_KHAU)))).isEqualTo("NO_RECENT_DENIAL");
    }

    @Test
    @DisplayName("CHK-07: nhập sai tài khoản quản lý quá 5 lần thì khoá nhập, kể cả lần sau nhập đúng")
    void gioiHanNhapSai() throws Exception {
        long a = khach("Khách bị khoá nhập", "0909971451");
        assertThat(tuChoi(a)).isEqualTo("NO_VALID_ENTITLEMENT");
        for (int i = 0; i < CheckInQuayService.NHAP_SAI_TOI_DA; i++) {
            assertThat(maLoi(() -> quay.ngoaiLe(ngoaiLe(a, "Thử", "admin-971", "sai")))).isEqualTo("PERMISSION_DENIED");
        }
        assertThat(maLoi(() -> quay.ngoaiLe(ngoaiLe(a, "Thử", "admin-971", MAT_KHAU)))).isEqualTo("TOO_MANY_ATTEMPTS");
        assertThat(so("SELECT count(*) FROM access_visits WHERE tenant_id = " + TENANT)).isZero();
    }

    @Test
    @DisplayName("CHK-02 (3): vé trải nghiệm MBS còn buổi → vào được, trừ 1 buổi trên vé")
    void veTraiNghiem() throws Exception {
        long a = khach("Khách thử", "0909971501");
        long ve;
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            long sp = mot(st, "INSERT INTO products (tenant_id, code, name, product_type, revenue_category,"
                    + " requires_contract) VALUES (" + TENANT + ", 'VE-971', 'Vé gym 2 buổi', 'trial_pass', 'MBS', false)"
                    + " RETURNING id");
            long v = mot(st, "INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from,"
                    + " list_price_gross, tax_rate, duration_months, duration_days, trial_service, trial_mode,"
                    + " trial_units) VALUES (" + TENANT + ", " + sp + ", 1, now() - interval '10 day', 0, 0, 0, 1,"
                    + " 'mbs', 'sessions', 2) RETURNING id");
            ve = mot(st, "INSERT INTO trial_passes (tenant_id, code, product_id, product_version_id, customer_id,"
                    + " branch_id, service, mode, units_total, status, issued_by, valid_to) VALUES (" + TENANT
                    + ", 'TRV-971', " + sp + ", " + v + ", " + a + ", " + b1 + ", 'mbs', 'sessions', 2, 'active', "
                    + userId + ", now() + interval '7 day') RETURNING id");
        }
        CheckInQuayViews.HoSo hs = quay.hoSo(a, b1);
        assertThat(hs.quyen()).singleElement().satisfies(q -> {
            assertThat(q.loai()).isEqualTo("ve-trai-nghiem");
            assertThat(q.conLai()).isEqualTo(2);
            assertThat(q.truLuot()).isTrue();
        });
        assertThat(quay.tim("trv-971", b1, true).khach()).singleElement()
                .satisfies(k -> assertThat(k.theo()).isEqualTo("qr"));

        CheckInQuayViews.KetQua kq = quay.vaoCua(new CheckInQuayViews.VaoCua(String.valueOf(a), String.valueOf(b1), null, null));
        assertThat(kq.ketQua()).isEqualTo("cho-vao");
        assertThat(kq.luot().kieu()).isEqualTo("trial");
        assertThat(kq.truLuot()).isEqualTo(1);
        assertThat(kq.conLai()).isEqualTo(1);
        assertThat(so("SELECT units_used FROM trial_passes WHERE id = " + ve)).isEqualTo(1);
        assertThat(so("SELECT count(*) FROM trial_pass_uses WHERE trial_pass_id = " + ve)).isEqualTo(1);
    }

    @Test
    @DisplayName("CHK-10 / AC-054: chỉ có gói PT — ngoài khung bị từ chối NO_BOOKING_IN_WINDOW; trong khung vào được, lịch sang Khách đã vào")
    void lichPtTrongKhungGio() throws Exception {
        clubTimeNearNoon();
        long a = khach("Khách PT", "0909971601");
        long[] pt = goi(a, b1, "active", "now() + interval '100 day'", 12, "pt");
        long xa = lich(a, pt, "now() + interval '40 minute'");

        assertThat(tuChoi(a)).as("40 phút trước giờ tập: chưa mở (mặc định 30 phút)").isEqualTo("NO_BOOKING_IN_WINDOW");

        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            st.executeUpdate("UPDATE sessions SET starts_at = now() + interval '20 minute', ends_at = now() + interval '80 minute'"
                    + " WHERE id = (SELECT session_id FROM bookings WHERE id = " + xa + ")");
        }
        CheckInQuayViews.KetQua kq = quay.vaoCua(new CheckInQuayViews.VaoCua(String.valueOf(a), String.valueOf(b1), null, null));
        assertThat(kq.ketQua()).isEqualTo("cho-vao");
        assertThat(kq.luot().kieu()).isEqualTo("pt_booking");
        assertThat(kq.truLuot()).as("buổi PT trừ theo buổi (PTB-07), không theo lượt vào cửa").isZero();
        assertThat(kq.lichPtCheckIn()).isEqualTo(String.valueOf(xa));
        assertThat(chuoi("SELECT status FROM bookings WHERE id = " + xa)).isEqualTo("checked_in");
        assertThat(so("SELECT count(*) FROM booking_events WHERE booking_id = " + xa + " AND to_status = 'checked_in'"))
                .isEqualTo(1);
        assertThat(chuoi("SELECT reason FROM booking_events WHERE booking_id = " + xa + " AND to_status = 'checked_in'"))
                .isEqualTo("Vào cửa tại quầy");
        assertThat(so("SELECT count(*) FROM access_visits WHERE tenant_id = " + TENANT + " AND booking_id = " + xa))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("Sổ lỗi #8: khách đến muộn quá ân hạn nhưng buổi chưa hết giờ → vẫn ghi nhận buổi PT")
    void latePtCustomerStillCheckedIn() throws Exception {
        clubTimeNearNoon();
        long a = khach("Khách PT muộn", "0909971602");
        long[] pt = goi(a, b1, "active", "now() + interval '100 day'", 12, "pt");
        long muon = lich(a, pt, "now() - interval '30 minute'");

        CheckInQuayViews.KetQua kq = quay.vaoCua(new CheckInQuayViews.VaoCua(String.valueOf(a), String.valueOf(b1), null, null));
        assertThat(kq.ketQua()).isEqualTo("cho-vao");
        assertThat(kq.lichPtCheckIn()).isEqualTo(String.valueOf(muon));
        assertThat(chuoi("SELECT status FROM bookings WHERE id = " + muon)).isEqualTo("checked_in");
    }

    @Test
    @DisplayName("quyền theo CLB: lễ tân CLB 1 không check-in được ở CLB 2")
    void quyenTheoClb() throws Exception {
        long a = khach("Khách", "0909971701");
        assertThatThrownBy(() -> quay.hoSo(a, b2))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getStatus()).isEqualTo(403));
    }

    // ═══════════════════════════════ Mã QR vào cửa ═══════════════════════════════

    @Test
    @DisplayName("mã QR: chưa có gói thì chưa cấp; cấp xong quét ra đúng khách; cấp lại / thu hồi thì mã cũ hết dùng")
    void maQrVaoCua() throws Exception {
        long a = khach("Khách QR", "0909971801");
        assertThat(maLoi(() -> maQr.cap(a, b1))).isEqualTo("NO_ACTIVE_PACKAGE");
        assertThat(maQr.trangThai(a, b1).coGoi()).isFalse();

        goi(a, b1, "active", "now() + interval '100 day'", null);
        CheckInQuayViews.MaQr ma1 = maQr.cap(a, b1);
        assertThat(ma1.ma()).startsWith("VFL-").hasSize(36);
        assertThat(ma1.hetHanLuc()).isNotNull();
        assertThat(so("SELECT count(*) FROM access_tokens WHERE tenant_id = " + TENANT
                + " AND token_hash = '" + ma1.ma() + "'")).as("chỉ lưu bản băm, không lưu mã gốc").isZero();

        assertThat(quay.tim(ma1.ma(), b1, true).khach()).singleElement().satisfies(k -> {
            assertThat(k.id()).isEqualTo(String.valueOf(a));
            assertThat(k.theo()).isEqualTo("qr");
        });
        CheckInQuayViews.TrangThaiMaQr tt = maQr.trangThai(a, b1);
        assertThat(tt.coMa()).isTrue();
        assertThat(tt.capLuc()).isNotNull();

        CheckInQuayViews.MaQr ma2 = maQr.cap(a, b1);
        assertThat(ma2.ma()).isNotEqualTo(ma1.ma());
        assertThat(quay.tim(ma1.ma(), b1, true).maLyDo()).as("mã cũ bị thu hồi").isEqualTo("CUSTOMER_NOT_FOUND");
        assertThat(quay.tim(ma2.ma(), b1, true).khach()).hasSize(1);

        maQr.thuHoi(a, b1);
        assertThat(quay.tim(ma2.ma(), b1, true).maLyDo()).isEqualTo("CUSTOMER_NOT_FOUND");
        assertThat(maQr.trangThai(a, b1).coMa()).isFalse();
        assertThat(so("SELECT count(*) FROM audit_logs WHERE tenant_id = " + TENANT
                + " AND action IN ('ACCESS_QR_ISSUE', 'ACCESS_QR_REVOKE')")).isEqualTo(3);
    }

    @Test
    @DisplayName("mã QR: lễ tân CLB 1 không cấp được mã ở CLB 2")
    void maQrTheoClb() throws Exception {
        long a = khach("Khách QR 2", "0909971802");
        goi(a, b1, "active", "now() + interval '100 day'", null);
        assertThatThrownBy(() -> maQr.cap(a, b2))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getStatus()).isEqualTo(403));
    }

    // ═══════════════════════════════ Dựng dữ liệu ═══════════════════════════════

    private String tuChoi(long khach) {
        CheckInQuayViews.KetQua kq = quay.vaoCua(new CheckInQuayViews.VaoCua(String.valueOf(khach), String.valueOf(b1),
                null, null));
        assertThat(kq.ketQua()).isEqualTo("tu-choi");
        assertThat(kq.luot()).isNotNull();
        assertThat(kq.lyDo()).isNotBlank();
        return kq.maLyDo();
    }

    private void leTan() {
        dangNhap(world.principal(TENANT, CustomerScopeFixtures.ROLE_STAFF, b1));
    }

    private static CheckInQuayViews.NgoaiLe ngoaiLe(long khach, String lyDo, String quanLy, String matKhau) {
        return new CheckInQuayViews.NgoaiLe(String.valueOf(khach), String.valueOf(BRANCH1), lyDo, null, quanLy, matKhau);
    }

    private static String maLoi(org.assertj.core.api.ThrowableAssert.ThrowingCallable goi) {
        try {
            goi.call();
        } catch (ProblemException e) {
            return e.getCode();
        } catch (Throwable e) {
            throw new AssertionError(e);
        }
        throw new AssertionError("không ném lỗi");
    }

    private void xoaDemNhapSai() {
        var khoa = redis.keys("checkin-override:sai:" + TENANT + ":*");
        if (khoa != null && !khoa.isEmpty()) redis.delete(khoa);
    }

    private void dangNhap(TenantUserPrincipal p) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }

    private long khach(String ten, String sdt) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            return mot(st, "INSERT INTO customers (tenant_id, full_name, phone) VALUES (" + TENANT + ", '" + ten
                    + "', '" + sdt + "') RETURNING id");
        }
    }

    private long[] goi(long khach, long clb, String trangThai, String hetHan, Integer soLuot) throws Exception {
        return goi(khach, clb, trangThai, hetHan, soLuot, "access");
    }

    /** @return {orderId, membershipId, participantId, entitlementId} */
    private long[] goi(long khach, long clb, String trangThai, String hetHan, Integer soLuot, String loai)
            throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            String so = "CK971-" + (++soDon);
            long don = mot(st, "INSERT INTO orders (tenant_id, order_no, branch_id, customer_id, channel, status, currency,"
                    + " created_by) VALUES (" + TENANT + ", '" + so + "', " + clb + ", " + khach
                    + ", 'contract', 'confirmed', 'VND', " + userId + ") RETURNING id");
            long dong = mot(st, "INSERT INTO order_items (tenant_id, order_id, line_no, product_version_id,"
                    + " description_snapshot, quantity, unit_price_gross, discount_rate, discount_amount, tax_rate,"
                    + " gross_amount, tax_amount, net_amount) VALUES (" + TENANT + ", " + don + ", 1, " + pv
                    + ", 'Gym 12 tháng', 1, 1000000, 0, 0, 0, 1000000, 0, 1000000) RETURNING id");
            boolean cho = "pending".equals(trangThai);
            long goi = mot(st, "INSERT INTO memberships (tenant_id, membership_no, order_item_id, status, activated_at,"
                    + " valid_from, valid_until, max_participants_snapshot, activation_payment_ratio_snapshot,"
                    + " cancel_cutoff_minutes_snapshot, deduct_late_cancel_snapshot, deduct_no_show_snapshot) VALUES ("
                    + TENANT + ", '" + so + "', " + dong + ", '" + trangThai + "', "
                    + (cho ? "null, null, null" : "now() - interval '100 day', now() - interval '100 day', " + hetHan)
                    + ", 1, 1, 0, false, false) RETURNING id");
            st.executeUpdate("INSERT INTO membership_branch_access (tenant_id, membership_id, branch_id) VALUES ("
                    + TENANT + ", " + goi + ", " + clb + ")");
            long ghe = mot(st, "INSERT INTO membership_participants (tenant_id, membership_id, customer_id, is_bearer,"
                    + " valid_from, created_at, updated_at) VALUES (" + TENANT + ", " + goi + ", " + khach
                    + ", false, now() - interval '100 day', now(), now()) RETURNING id");
            long quyen = mot(st, "INSERT INTO membership_entitlements (tenant_id, membership_id, participant_id,"
                    + " service_type_id, usage_kind, is_unlimited, initial_units_snapshot) VALUES (" + TENANT + ", "
                    + goi + ", " + ghe + ", " + dichVu + ", '" + loai + "', " + (soLuot == null) + ", " + soLuot
                    + ") RETURNING id");
            if (soLuot != null) {
                st.executeUpdate("INSERT INTO usage_ledger (tenant_id, entitlement_id, entry_type, delta_units,"
                        + " created_by, idempotency_key) VALUES (" + TENANT + ", " + quyen + ", 'grant', " + soLuot
                        + ", " + userId + ", 'grant-" + quyen + "')");
            }
            return new long[]{don, goi, ghe, quyen};
        }
    }

    private long lich(long khach, long[] goiPt, String batDau) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            long s = mot(st, "INSERT INTO sessions (tenant_id, branch_id, service_type_id, session_kind, name, status,"
                    + " capacity, starts_at, ends_at, created_by, created_at, updated_at) VALUES (" + TENANT + ", "
                    + b1 + ", " + dichVu + ", 'pt', 'PT 1-1', 'scheduled', 1, " + batDau + ", " + batDau
                    + " + interval '1 hour', " + userId + ", now(), now()) RETURNING id");
            return mot(st, "INSERT INTO bookings (tenant_id, session_id, customer_id, participant_id, entitlement_id,"
                    + " status, reserved_units, consumption_cycle, is_trial, created_by, created_at, updated_at) VALUES ("
                    + TENANT + ", " + s + ", " + khach + ", " + goiPt[2] + ", " + goiPt[3]
                    + ", 'confirmed', 1, 1, false, " + userId + ", now(), now()) RETURNING id");
        }
    }

    /**
     * Puts club B1 in a fixed-offset timezone where local time is between 12:00 and 13:00, so tests that move
     * times by tens of minutes stay within the same club day whenever CI runs (near midnight in Vietnam too).
     */
    private void clubTimeNearNoon() throws Exception {
        int offset = 12 - OffsetDateTime.now(ZoneOffset.UTC).getHour(); // -11..12, a valid Etc/GMT offset
        // Etc/GMT names have the sign inverted: UTC+7 is Etc/GMT-7.
        clubTimezone(offset == 0 ? "Etc/GMT" : "Etc/GMT" + (offset > 0 ? "-" : "+") + Math.abs(offset));
    }

    private void clubTimezone(String zone) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            st.executeUpdate("UPDATE branches SET timezone = '" + zone + "' WHERE tenant_id = " + TENANT + " AND id = " + b1);
        }
    }

    /** Lùi mọi lượt vào của khách {@code phut} phút — như thể khách vào từ trước đó. */
    private void lui(long khach, int phut) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            st.executeUpdate("UPDATE access_visits SET checked_in_at = checked_in_at - interval '" + phut + " minute',"
                    + " checked_out_at = checked_out_at - interval '" + phut + " minute'"
                    + " WHERE tenant_id = " + TENANT + " AND customer_id = " + khach);
        }
    }

    private void don() throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            for (String sql : List.of(
                    "DELETE FROM booking_events WHERE tenant_id = " + TENANT,
                    "DELETE FROM access_tokens WHERE tenant_id = " + TENANT,
                    "UPDATE access_visits SET denied_attempt_id = NULL WHERE tenant_id = " + TENANT,
                    "DELETE FROM access_attempts WHERE tenant_id = " + TENANT,
                    "DELETE FROM usage_ledger WHERE tenant_id = " + TENANT,
                    "DELETE FROM access_visits WHERE tenant_id = " + TENANT,
                    "DELETE FROM bookings WHERE tenant_id = " + TENANT,
                    "DELETE FROM sessions WHERE tenant_id = " + TENANT,
                    "DELETE FROM membership_entitlements WHERE tenant_id = " + TENANT,
                    "DELETE FROM service_types WHERE tenant_id = " + TENANT,
                    "DELETE FROM notifications WHERE tenant_id = " + TENANT,
                    "DELETE FROM renewal_milestones WHERE tenant_id = " + TENANT,
                    "DELETE FROM lead_owner_history WHERE tenant_id = " + TENANT)) {
                try {
                    st.executeUpdate(sql);
                } catch (SQLException ignored) {
                    // Bảng không có ở schema này.
                }
            }
        }
        world.removeWorld(TENANT);
    }

    private void nguCanh(Statement st) throws Exception {
        st.execute("SELECT set_config('crm.tenant_id', '" + TENANT + "', false)");
        st.execute("SELECT set_config('crm.user_id', '" + userId + "', false)");
    }

    private long so(String sql) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            return mot(st, sql);
        }
    }

    private String chuoi(String sql) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }

    private static long mot(Statement st, String sql) throws Exception {
        try (ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }
}
