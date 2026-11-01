package vn.vfl.crm.integration;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.repository.MembershipChangeRequestRepository;
import vn.vfl.crm.service.membership.renewal.GoiSapHetHanService;
import vn.vfl.crm.service.membership.renewal.RenewalJobService;
import vn.vfl.crm.service.sales.PhiYeuCauService;
import vn.vfl.crm.service.thongbao.DotFJobService;
import vn.vfl.crm.service.thongbao.ThongBaoGhi;
import vn.vfl.crm.service.thongbao.ThongBaoJobService;
import vn.vfl.crm.service.thongbao.ThongBaoService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Đợt E (phần còn lại) và đợt F, chạy trên schema thật (V37, V38).
 *
 * <ul>
 *   <li>ORD-06 / BR-53: yêu cầu có phí chỉ áp dụng khi đơn phí đã thu đủ (FEE_NOT_PAID).</li>
 *   <li>JOB-04 / REN-02: Lead tái tục ở mốc 30 ngày, việc nhắc ở mốc 15 / 7, chạy lại không tạo
 *       trùng (AC-068); RPT-07 liệt kê gói sắp hết hạn.</li>
 *   <li>SYS-15: đổi trạng thái gói thì hồ sơ hội viên đổi theo (AC-102); JOB-18 sửa hồ sơ lệch
 *       và ghi nhật ký (AC-103).</li>
 *   <li>PTB-12: lịch PT Chờ xác nhận quá hạn tự huỷ, không giữ buổi.</li>
 *   <li>SYS-05: job sinh thông báo, không trùng khi chạy lại, tự đóng khi điều kiện hết.</li>
 * </ul>
 */
@RequiresTestDatabase
@DisplayName("Đợt F: phí theo yêu cầu, tái tục, đồng bộ hội viên, PTB-12, thông báo")
class DotFIT {

    private static final long TENANT = 951L;

    @Autowired private TenantFixtures tenants;
    @Autowired private PlatformTransactionManager txManager;
    @Autowired private MembershipChangeRequestRepository changeRequests;
    @Autowired private PhiYeuCauService phi;
    @Autowired private RenewalJobService renewal;
    @Autowired private GoiSapHetHanService sapHetHan;
    @Autowired private DotFJobService dotF;
    @Autowired private ThongBaoJobService thongBaoJob;
    @Autowired private ThongBaoService thongBao;
    @Autowired private ThongBaoGhi thongBaoGhi;
    @PersistenceContext private EntityManager em;

    private CustomerScopeFixtures world;
    private long userId;
    private long branch;
    private long khach;
    private long nguoiNhan;
    private long goi;
    private long requestId;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        don();
        world.seedWorld(TENANT, "t951");
        world.grantAllPermissions(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        userId = world.userId(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        branch = world.branch1(TENANT);
        khach = world.customerAtB1(TENANT);
        var p = world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN, branch);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
        dungDuLieu();
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        don();
    }

    // ═══════════════════════════════ ORD-06 ═══════════════════════════════

    @Test
    @DisplayName("chuyển nhượng có phí: lập đơn phí theo số đã nhập; chưa thu đủ thì FEE_NOT_PAID; thu xong thì qua")
    void phiChuyenNhuongChanApDung() throws Exception {
        Long[] donId = new Long[1];
        tx(() -> donId[0] = phi.lapChoYeuCau(TENANT, changeRequests.findByTenantIdAndId(TENANT, requestId).orElseThrow(),
                PhiYeuCauService.LOAI_CHUYEN_NHUONG, 1, new BigDecimal("500000")).getId());
        // QĐ1: phí nhập 500.000 là tiền chưa VAT; sản phẩm phí thuế 8% → khách trả 540.000.
        assertThat(phi.tongPhaiThu(donId[0])).isEqualByComparingTo("540000");
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            assertThat(chuoi(st, "SELECT order_kind || '|' || change_request_id FROM orders WHERE id = " + donId[0]))
                    .isEqualTo("service_fee|" + requestId);
        }
        // Lập lại không sinh đơn thứ hai.
        tx(() -> assertThat(phi.lapChoYeuCau(TENANT, changeRequests.findByTenantIdAndId(TENANT, requestId).orElseThrow(),
                PhiYeuCauService.LOAI_CHUYEN_NHUONG, 1, new BigDecimal("500000"))).isNull());

        assertThatThrownBy(() -> tx(() -> phi.kiemDaThuYeuCau(TENANT, requestId)))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getCode()).isEqualTo("FEE_NOT_PAID"));

        thuXacNhan(donId[0], "540000");
        tx(() -> phi.kiemDaThuYeuCau(TENANT, requestId));
    }

    @Test
    @DisplayName("chưa khai sản phẩm phí cho loại yêu cầu thì FEE_PRODUCT_MISSING")
    void thieuSanPhamPhi() {
        assertThatThrownBy(() -> tx(() -> phi.lapChoYeuCau(TENANT,
                changeRequests.findByTenantIdAndId(TENANT, requestId).orElseThrow(),
                PhiYeuCauService.LOAI_GIA_HAN, 3, null)))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getCode()).isEqualTo("FEE_PRODUCT_MISSING"));
    }

    // ═══════════════════════════════ JOB-04 / RPT-07 ═══════════════════════════════

    @Test
    @DisplayName("gói còn 10 ngày: một Lead tái tục + mốc 30 và 15; chạy lại không tạo thêm (AC-068); RPT-07 thấy gói")
    void taiTucMotLead() throws Exception {
        datHetHan("now() + interval '10 day'");

        var lan1 = renewal.quet(TENANT);
        assertThat(lan1.leadMoi()).isEqualTo(1);
        assertThat(lan1.viecNhac()).isEqualTo(1);
        var lan2 = renewal.quet(TENANT);
        assertThat(lan2.leadMoi()).isZero();
        assertThat(lan2.viecNhac()).isZero();

        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            assertThat(chuoi(st, "SELECT count(*) || '|' || min(opportunity_type) || '|' || min(stage)"
                    + " || '|' || min(source_membership_id) FROM leads WHERE tenant_id = " + TENANT))
                    .as("không có Sale bán gói còn làm → Lead ở Mới")
                    .isEqualTo("1|renewal|new|" + goi);
            assertThat(chuoi(st, "SELECT string_agg(milestone, ',' ORDER BY milestone) FROM renewal_milestones"
                    + " WHERE tenant_id = " + TENANT)).isEqualTo("15,30");
            assertThat(chuoi(st, "SELECT count(*) FROM lead_tasks WHERE tenant_id = " + TENANT)).isEqualTo("1");
        }

        var ds = sapHetHan.danhSach(null);
        assertThat(ds).singleElement().satisfies(d -> {
            assertThat(d.membershipId()).isEqualTo(String.valueOf(goi));
            assertThat(d.leadId()).isNotNull();
            assertThat(d.conNgay()).isBetween(9, 11);
        });

        // 01/11 — tab "Gói sắp hết hạn" của Sale: chỉ gói của khách mình phụ trách, ở mọi CLB.
        assertThat(sapHetHan.danhSach(null, true)).as("Lead tái tục chưa giao cho mình").isEmpty();
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            st.executeUpdate("UPDATE leads SET assigned_sale_id = "
                    + world.employeeId(TENANT, CustomerScopeFixtures.ROLE_ADMIN)
                    + " WHERE tenant_id = " + TENANT + " AND source_membership_id = " + goi);
        }
        assertThat(sapHetHan.danhSach(null, true)).singleElement()
                .satisfies(d -> assertThat(d.membershipId()).isEqualTo(String.valueOf(goi)));
    }

    @Test
    @DisplayName("JOB-04 chạy được khi các cột NOT NULL của Lead / lịch sử không có mặc định (DB dựng từ Supabase — lỗi UI 23–24/10)")
    void taiTucKhongCanMacDinhThoiGian() throws Exception {
        datHetHan("now() + interval '10 day'");
        try {
            sqlAdmin("ALTER TABLE leads ALTER COLUMN created_at DROP DEFAULT, ALTER COLUMN updated_at DROP DEFAULT");
            sqlAdmin("ALTER TABLE lead_owner_history ALTER COLUMN created_at DROP DEFAULT,"
                    + " ALTER COLUMN is_migration_snapshot DROP DEFAULT");
            sqlAdmin("ALTER TABLE lead_stage_history ALTER COLUMN changed_at DROP DEFAULT,"
                    + " ALTER COLUMN is_migration_snapshot DROP DEFAULT");
            assertThat(renewal.quet(TENANT).leadMoi()).isEqualTo(1);
        } finally {
            sqlAdmin("ALTER TABLE leads ALTER COLUMN created_at SET DEFAULT now(), ALTER COLUMN updated_at SET DEFAULT now()");
            sqlAdmin("ALTER TABLE lead_owner_history ALTER COLUMN created_at SET DEFAULT now(),"
                    + " ALTER COLUMN is_migration_snapshot SET DEFAULT false");
            sqlAdmin("ALTER TABLE lead_stage_history ALTER COLUMN changed_at SET DEFAULT now(),"
                    + " ALTER COLUMN is_migration_snapshot SET DEFAULT false");
        }
    }

    @Test
    @DisplayName("FAIL-02: khách có Lead mở cùng nhu cầu → không đếm Lead mới; số việc nhắc trả về bằng số dòng vừa tạo")
    void taiTucBoDemKhopDuLieu() throws Exception {
        datHetHan("now() + interval '10 day'");
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            st.executeUpdate("INSERT INTO leads (tenant_id, customer_id, branch_id, stage, opportunity_type,"
                    + " interested_service_id, created_at, updated_at)"
                    + " SELECT " + TENANT + ", " + khach + ", " + branch + ", 'new', 'new_sale',"
                    + " (SELECT min(service_type_id) FROM membership_entitlements WHERE membership_id = " + goi + "),"
                    + " now(), now()");
        }
        long leadTruoc = dem("leads");
        long viecTruoc = dem("lead_tasks");

        var kq = renewal.quet(TENANT);

        assertThat(kq.leadMoi()).as("Lead mở cùng nhu cầu được dùng lại, không phải Lead mới").isZero();
        assertThat((long) kq.leadMoi()).isEqualTo(dem("leads") - leadTruoc);
        assertThat((long) kq.viecNhac()).isEqualTo(dem("lead_tasks") - viecTruoc).isPositive();
        assertThat(renewal.quet(TENANT)).isEqualTo(new RenewalJobService.KetQua(0, 0));
    }

    private long dem(String bang) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            return Long.parseLong(chuoi(st, "SELECT count(*) FROM " + bang + " WHERE tenant_id = " + TENANT));
        }
    }

    private void sqlAdmin(String s) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.execute(s);
        }
    }

    @Test
    @DisplayName("gói còn 60 ngày thì chưa tới mốc; gói đã có gói nối tiếp thì bỏ qua")
    void taiTucChuaToiMoc() throws Exception {
        datHetHan("now() + interval '60 day'");
        assertThat(renewal.quet(TENANT).leadMoi()).isZero();

        datHetHan("now() + interval '5 day'");
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            st.executeUpdate("INSERT INTO memberships (tenant_id, membership_no, order_item_id, instance_no, status,"
                    + " max_participants_snapshot, activation_payment_ratio_snapshot, cancel_cutoff_minutes_snapshot,"
                    + " deduct_late_cancel_snapshot, deduct_no_show_snapshot, previous_membership_id)"
                    + " SELECT tenant_id, 'MEM-F-951-2', order_item_id, 2, 'pending', 1, 1, 0, false, false, id"
                    + " FROM memberships WHERE id = " + goi);
        }
        assertThat(renewal.quet(TENANT)).isEqualTo(new RenewalJobService.KetQua(0, 0));
    }

    // ═══════════════════════════════ SYS-15 / JOB-18 ═══════════════════════════════

    @Test
    @DisplayName("gói đổi trạng thái thì hồ sơ hội viên đổi theo (AC-102)")
    void hoiVienTheoGoi() throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            assertThat(trangThaiHoiVien(st)).isEqualTo("active");
            st.executeUpdate("UPDATE memberships SET status = 'frozen' WHERE id = " + goi);
            assertThat(trangThaiHoiVien(st)).isEqualTo("frozen");
            st.executeUpdate("UPDATE memberships SET status = 'expired' WHERE id = " + goi);
            assertThat(trangThaiHoiVien(st)).isEqualTo("expired");
            st.executeUpdate("UPDATE memberships SET status = 'active' WHERE id = " + goi);
            assertThat(trangThaiHoiVien(st)).isEqualTo("active");
            /* Gói hẹn ngày bắt đầu (gói nối tiếp REN-07 / mua trước ngày tập) vẫn là hội viên đang
               hoạt động — không được rơi về Hết hạn trong lúc chờ tới ngày. */
            st.executeUpdate("UPDATE memberships SET status = 'scheduled', scheduled_activation_at = now() + interval '3 day'"
                    + " WHERE id = " + goi);
            assertThat(trangThaiHoiVien(st)).isEqualTo("active");
        }
    }

    @Test
    @DisplayName("JOB-18: hồ sơ lệch thì sửa + ghi nhật ký; hồ sơ khách ngừng dùng thì báo Quản lý CLB")
    void doiSoatHoiVien() throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            st.executeUpdate("UPDATE members SET status = 'expired' WHERE tenant_id = " + TENANT);
        }
        int[] kq = dotF.doiSoatHoiVien(TENANT);
        assertThat(kq[0]).isEqualTo(1);
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            assertThat(trangThaiHoiVien(st)).isEqualTo("active");
            assertThat(chuoi(st, "SELECT before_data->>'status' || '>' || (after_data->>'status') FROM audit_logs"
                    + " WHERE tenant_id = " + TENANT + " AND action = 'SYNC_STATUS'")).isEqualTo("expired>active");
            nguCanh(st);
            st.executeUpdate("UPDATE customers SET archived_at = now() WHERE id = " + khach);
        }
        assertThat(dotF.doiSoatHoiVien(TENANT)).containsExactly(0, 1);
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            assertThat(chuoi(st, "SELECT count(*) FROM notifications WHERE tenant_id = " + TENANT
                    + " AND event_code = 'hoi_vien.lech' AND recipient_user_id = " + userId
                    + " AND resolved_at IS NULL")).isEqualTo("1");
        }
    }

    // ═══════════════════════════════ PTB-12 ═══════════════════════════════

    @Test
    @DisplayName("PTB-12: lịch PT chờ xác nhận quá hạn tự huỷ, trả chỗ giữ, ghi sự kiện, báo người đặt")
    void huyLichPtQuaHan() throws Exception {
        long booking;
        long bookingMoi;
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            long dv = mot(st, "INSERT INTO service_types (tenant_id, code, name, is_active, created_at, updated_at)"
                    + " VALUES (" + TENANT + ", 'PT951', 'PT', true, now(), now()) RETURNING id");
            booking = lichPt(st, dv, "now() + interval '2 day'", "now() - interval '13 hour'", khach);
            bookingMoi = lichPt(st, dv, "now() + interval '3 day'", "now() - interval '1 hour'", nguoiNhan);
        }
        assertThat(dotF.huyLichPtQuaHan(TENANT)).isEqualTo(1);
        assertThat(dotF.huyLichPtQuaHan(TENANT)).isZero();
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            assertThat(chuoi(st, "SELECT status || '|' || reserved_units FROM bookings WHERE id = " + booking))
                    .isEqualTo("cancelled|0");
            assertThat(chuoi(st, "SELECT status FROM bookings WHERE id = " + bookingMoi)).isEqualTo("pending");
            assertThat(chuoi(st, "SELECT count(*) FROM booking_events WHERE booking_id = " + booking
                    + " AND to_status = 'cancelled'")).isEqualTo("1");
            assertThat(chuoi(st, "SELECT count(*) FROM notifications WHERE tenant_id = " + TENANT
                    + " AND event_code = 'lich_pt.tu_huy' AND recipient_user_id = " + userId)).isEqualTo("1");
        }
    }

    // ═══════════════════════════════ SYS-05 ═══════════════════════════════

    @Test
    @DisplayName("FAIL-04: duyệt xong thì việc chờ duyệt đóng ngay; job chạy lại không mở lại")
    void dongViecDuyetNgay() throws Exception {
        thongBaoJob.sinh(TENANT);
        String mo = "SELECT count(*) FROM notifications WHERE tenant_id = " + TENANT
                + " AND event_code = 'duyet.yeu_cau_goi' AND entity_id = " + requestId + " AND resolved_at IS NULL";
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            assertThat(Long.parseLong(chuoi(st, mo))).isPositive();
            nguCanh(st);
            st.executeUpdate("UPDATE membership_change_requests SET status = 'approved', decided_by = " + userId
                    + ", decided_at = now() WHERE id = " + requestId);
        }
        tx(() -> assertThat(thongBaoGhi.dongViecDuyet("yeu_cau_goi", requestId)).isPositive());
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            assertThat(chuoi(st, mo)).isEqualTo("0");
        }
        thongBaoJob.sinh(TENANT);
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            assertThat(chuoi(st, mo)).isEqualTo("0");
        }
    }

    @Test
    @DisplayName("SYS-05: Lead chưa giao sinh thông báo một lần cho người giao Lead; giao xong thì tự đóng")
    void thongBaoLeadChuaGiao() throws Exception {
        datHetHan("now() + interval '20 day'");
        renewal.quet(TENANT);

        thongBaoJob.sinh(TENANT);
        thongBaoJob.sinh(TENANT);
        var hop = thongBao.hopThu(false, 50);
        assertThat(hop.items()).filteredOn(t -> "lead.chua_giao".equals(t.suKien())).hasSize(1);
        assertThat(hop.chuaDoc()).isGreaterThanOrEqualTo(1);

        assertThat(hop.items()).filteredOn(t -> "lead.chua_giao".equals(t.suKien()))
                .singleElement().satisfies(t -> assertThat(t.doiTuong()).isEqualTo("lead"));
        assertThat(hop.items()).filteredOn(t -> "lead.chua_giao".equals(t.suKien()))
                .singleElement().satisfies(t -> assertThat(t.doiTuong()).isEqualTo("lead"));
        String id = hop.items().stream().filter(t -> "lead.chua_giao".equals(t.suKien())).findFirst().orElseThrow().id();
        thongBao.daDoc(Long.parseLong(id));
        assertThat(thongBao.hopThu(false, 50).items()).filteredOn(t -> id.equals(t.id()))
                .singleElement().satisfies(t -> assertThat(t.daDoc()).isTrue());

        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            st.executeUpdate("UPDATE leads SET stage = 'assigned', assigned_sale_id = "
                    + world.employeeId(TENANT, CustomerScopeFixtures.ROLE_ADMIN) + " WHERE tenant_id = " + TENANT);
        }
        thongBaoJob.sinh(TENANT);
        assertThat(thongBao.hopThu(false, 50).items()).filteredOn(t -> "lead.chua_giao".equals(t.suKien())).isEmpty();
    }

    // ═══════════════════════════════ Dựng dữ liệu ═══════════════════════════════

    private void tx(Runnable r) {
        new TransactionTemplate(txManager).executeWithoutResult(s -> {
            em.createNativeQuery("SELECT set_config('crm.tenant_id', :t, true)")
                    .setParameter("t", String.valueOf(TENANT)).getSingleResult();
            r.run();
        });
    }

    private void dungDuLieu() throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            nguoiNhan = mot(st, "INSERT INTO customers (tenant_id, full_name, phone) VALUES (" + TENANT
                    + ", 'Người Nhận F', '0916951001') RETURNING id");
            long sp = mot(st, "INSERT INTO products (tenant_id, code, name, product_type, revenue_category)"
                    + " VALUES (" + TENANT + ", 'SP-F', 'Gói F 12 tháng', 'membership', 'MBS') RETURNING id");
            long pv = mot(st, "INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from,"
                    + " list_price_gross, tax_rate, duration_months, duration_days) VALUES (" + TENANT + ", " + sp
                    + ", 1, now() - interval '400 day', 1000000, 0, 12, 0) RETURNING id");
            long phiSp = mot(st, "INSERT INTO products (tenant_id, code, name, product_type, revenue_category,"
                    + " requires_contract, service_fee_kind) VALUES (" + TENANT + ", 'PHI-CN', 'Phí chuyển nhượng',"
                    + " 'service_fee', 'MBS', false, 'transfer') RETURNING id");
            st.executeUpdate("INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from,"
                    + " list_price_gross, tax_rate, duration_months, duration_days) VALUES (" + TENANT + ", " + phiSp
                    + ", 1, now() - interval '30 day', 300000, 0.08, 0, 0)");
            long don = mot(st, "INSERT INTO orders (tenant_id, order_no, branch_id, customer_id, channel, status,"
                    + " currency, created_by) VALUES (" + TENANT + ", 'ORD-F-951', " + branch + ", " + khach
                    + ", 'contract', 'confirmed', 'VND', " + userId + ") RETURNING id");
            long item = mot(st, "INSERT INTO order_items (tenant_id, order_id, line_no, product_version_id,"
                    + " description_snapshot, quantity, unit_price_gross, discount_rate, discount_amount, tax_rate,"
                    + " gross_amount, tax_amount, net_amount) VALUES (" + TENANT + ", " + don + ", 1, " + pv
                    + ", 'Gói F 12 tháng', 1, 1000000, 0, 0, 0, 1000000, 0, 1000000) RETURNING id");
            goi = mot(st, "INSERT INTO memberships (tenant_id, membership_no, order_item_id, status,"
                    + " activated_at, valid_from, valid_until, max_participants_snapshot,"
                    + " activation_payment_ratio_snapshot, cancel_cutoff_minutes_snapshot,"
                    + " deduct_late_cancel_snapshot, deduct_no_show_snapshot) VALUES (" + TENANT
                    + ", 'MEM-F-951', " + item + ", 'active', now() - interval '300 day', now() - interval '300 day',"
                    + " now() + interval '65 day', 1, 1, 0, false, false) RETURNING id");
            st.executeUpdate("INSERT INTO members (tenant_id, customer_id, home_branch_id, member_code, status,"
                    + " joined_at, created_at, updated_at) VALUES (" + TENANT + ", " + khach + ", " + branch
                    + ", 'HV-F-951', 'expired', now(), now(), now())");
            long ghe = mot(st, "INSERT INTO membership_participants (tenant_id, membership_id, customer_id,"
                    + " is_bearer, valid_from, created_at, updated_at) VALUES (" + TENANT + ", " + goi + ", " + khach
                    + ", false, now() - interval '300 day', now(), now()) RETURNING id");
            requestId = mot(st, "INSERT INTO membership_change_requests (tenant_id, membership_id, request_type,"
                    + " status, requested_by, requested_at, effective_at, expected_membership_updated_at, reason,"
                    + " new_customer_id, old_participant_id, transfer_fee_amount, transfer_fee_reason,"
                    + " idempotency_key) VALUES (" + TENANT + ", " + goi + ", 'transfer', 'requested', " + userId
                    + ", now(), now(), (SELECT updated_at FROM memberships WHERE id = " + goi
                    + "), 'Khách chuyển công tác', " + nguoiNhan + ", " + ghe
                    + ", 500000, 'Phí chuyển nhượng', 'f-951') RETURNING id");
            /* customers_auto_lead (V23) mở sẵn Lead "new_sale" cho khách mới. Khách đã mua gói thì
               Lead ấy đã chốt — bỏ đi để Lead tái tục không bị gộp vào (ux_leads_open_per_need). */
            st.executeUpdate("DELETE FROM lead_stage_history WHERE tenant_id = " + TENANT);
            st.executeUpdate("DELETE FROM leads WHERE tenant_id = " + TENANT);
        }
    }

    private void datHetHan(String bieuThuc) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            st.executeUpdate("UPDATE memberships SET valid_until = " + bieuThuc + " WHERE id = " + goi);
        }
    }

    private long lichPt(Statement st, long dichVu, String batDau, String datLuc, long khachHang) throws SQLException {
        long s = mot(st, "INSERT INTO sessions (tenant_id, branch_id, service_type_id, session_kind, name, status,"
                + " capacity, starts_at, ends_at, created_by, created_at, updated_at) VALUES (" + TENANT + ", "
                + branch + ", " + dichVu + ", 'pt', 'PT 1-1', 'scheduled', 1, " + batDau + ", " + batDau
                + " + interval '1 hour', " + userId + ", now(), now()) RETURNING id");
        return mot(st, "INSERT INTO bookings (tenant_id, session_id, customer_id, status, booked_at, reserved_units,"
                + " consumption_cycle, is_trial, created_by, created_at, updated_at) VALUES (" + TENANT + ", " + s
                + ", " + khachHang + ", 'pending', " + datLuc + ", 1, 1, true, " + userId + ", now(), now())"
                + " RETURNING id");
    }

    private void thuXacNhan(long orderId, String soTien) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            String k = "F951-" + orderId + "-" + System.nanoTime();
            st.executeUpdate("INSERT INTO payments (tenant_id, receipt_no, order_id, direction, method, amount,"
                    + " status, paid_at, received_by, idempotency_key, confirmed_at, confirmed_by) VALUES ("
                    + TENANT + ", '" + k + "', " + orderId + ", 'receipt', 'cash', " + soTien
                    + ", 'confirmed', now(), " + userId + ", '" + k + "', now(), " + userId + ")");
        }
    }

    private String trangThaiHoiVien(Statement st) throws SQLException {
        return chuoi(st, "SELECT status FROM members WHERE tenant_id = " + TENANT + " AND customer_id = " + khach);
    }

    private void don() throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            for (String sql : List.of(
                    "DELETE FROM notifications WHERE tenant_id = " + TENANT,
                    "DELETE FROM renewal_milestones WHERE tenant_id = " + TENANT,
                    "DELETE FROM lead_tasks WHERE tenant_id = " + TENANT,
                    "DELETE FROM lead_owner_history WHERE tenant_id = " + TENANT,
                    "DELETE FROM lead_stage_history WHERE tenant_id = " + TENANT,
                    "DELETE FROM leads WHERE tenant_id = " + TENANT,
                    "DELETE FROM booking_events WHERE tenant_id = " + TENANT,
                    "DELETE FROM bookings WHERE tenant_id = " + TENANT,
                    "DELETE FROM sessions WHERE tenant_id = " + TENANT,
                    "DELETE FROM service_types WHERE tenant_id = " + TENANT,
                    "DELETE FROM payments WHERE tenant_id = " + TENANT,
                    "DELETE FROM order_items WHERE order_id IN (SELECT id FROM orders WHERE tenant_id = " + TENANT
                            + " AND order_kind = 'service_fee')",
                    "DELETE FROM orders WHERE tenant_id = " + TENANT + " AND order_kind = 'service_fee'",
                    "DELETE FROM membership_change_requests WHERE tenant_id = " + TENANT,
                    "DELETE FROM membership_participants WHERE tenant_id = " + TENANT,
                    "DELETE FROM memberships WHERE tenant_id = " + TENANT,
                    "DELETE FROM members WHERE tenant_id = " + TENANT)) {
                try {
                    st.executeUpdate(sql);
                } catch (SQLException ignored) {
                    // Bảng không có ở schema này.
                }
            }
        }
        world.removeWorld(TENANT);
    }

    private void nguCanh(Statement st) throws SQLException {
        st.execute("SELECT set_config('crm.tenant_id', '" + TENANT + "', false)");
        st.execute("SELECT set_config('crm.user_id', '" + userId + "', false)");
    }

    private static long mot(Statement st, String sql) throws SQLException {
        try (ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private static String chuoi(Statement st, String sql) throws SQLException {
        try (ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }
}
