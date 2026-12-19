package vn.vfl.crm.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.khuonmat.KhuonMatViews;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.khuonmat.HoSoKhuonMatService;
import vn.vfl.crm.service.khuonmat.LenhKhuonMatBridge;
import vn.vfl.crm.service.khuonmat.ThietBiKhuonMatNhan;
import vn.vfl.crm.service.khuonmat.ThietBiKhuonMatService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Máy khuôn mặt DAH1017 → CRM (V60) trên schema thật, chạy như webhook thật: không có phiên đăng nhập, ứng dụng
 * kết nối bằng crm_app (RLS bật). Kịch bản T2–T11 của faceDetech/HANDOFF-DAH1017-VFL-CRM.md §8 và chấm công
 * nhân viên.
 */
@RequiresTestDatabase
@DisplayName("Máy khuôn mặt: nhật ký, ghép người, vào cửa hội viên, chấm công nhân viên")
class ThietBiKhuonMatIT {

    private static final long TENANT = 976L;
    private static final String SN = "976000";
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired private TenantFixtures tenants;
    @Autowired private ThietBiKhuonMatNhan nhan;
    @Autowired private ThietBiKhuonMatService service;
    @Autowired private LenhKhuonMatBridge lenh;
    @Autowired private HoSoKhuonMatService hoSo;

    private final ObjectMapper json = new ObjectMapper();
    private CustomerScopeFixtures world;
    private long adminId;
    private long b1;
    private long deviceId;
    private long deviceUserId;
    private long dichVu;
    private long pv;
    private int soDon;
    private int soBanGhi = 100;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        world.removeWorld(TENANT);
        world.seedWorld(TENANT, "t976");
        world.grantAllPermissions(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        adminId = world.userId(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        b1 = world.branch1(TENANT);
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            dichVu = mot(st, "INSERT INTO service_types (tenant_id, code, name, is_active, created_at, updated_at)"
                    + " VALUES (" + TENANT + ", 'GYM976', 'Gym', true, now(), now()) RETURNING id");
            long sp = mot(st, "INSERT INTO products (tenant_id, code, name, product_type, revenue_category)"
                    + " VALUES (" + TENANT + ", 'SP-FD', 'Gym 12 tháng', 'membership', 'MBS') RETURNING id");
            pv = mot(st, "INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from,"
                    + " list_price_gross, tax_rate, duration_months, duration_days) VALUES (" + TENANT + ", " + sp
                    + ", 1, now() - interval '400 day', 1000000, 0, 12, 0) RETURNING id");
        }
        // Quản lý khai báo máy: tạo tài khoản thietbi.<sn> + vai trò THIET_BI (CHECKIN_PERFORM) tại CLB 1.
        dangNhap(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        KhuonMatViews.ThietBi tb = service.taoThietBi(new KhuonMatViews.LuuThietBi(SN, null, "Cửa chính",
                String.valueOf(b1), "both", null, 600, true));
        deviceId = Long.parseLong(tb.id());
        assertThat(tb.taiKhoanHeThong()).isEqualTo("thietbi." + SN);
        deviceUserId = so("SELECT system_user_id FROM face_devices WHERE id = " + deviceId);
        SecurityContextHolder.clearContext(); // webhook: không có phiên
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        world.removeWorld(TENANT);
    }

    @Test
    @DisplayName("T2: máy chưa khai báo → 200 ignored, không ghi gì")
    void mayChuaKhaiBao() throws Exception {
        ResponseEntity<KhuonMatViews.KetQuaNhan> r = gui("999999", "1", "711", null, OffsetDateTime.now());
        assertThat(r.getStatusCode().value()).isEqualTo(200);
        assertThat(r.getBody().status()).isEqualTo("ignored");
        assertThat(so("SELECT count(*) FROM face_device_events WHERE tenant_id = " + TENANT)).isZero();
    }

    @Test
    @DisplayName("T5 + T3 + T7: customId = mã khách → tự ghép, lượt vào do máy; gửi lại → duplicate; 5 phút sau → không thêm lượt")
    void hoiVienVaoCua() throws Exception {
        long a = khach("Hội viên A", "0909976001");
        goi(a, b1, "now() + interval '100 day'");
        String ma = chuoi("SELECT customer_code FROM customers WHERE id = " + a);
        OffsetDateTime luc = OffsetDateTime.now().minusSeconds(5);

        var r = gui(SN, "501", "p-a", ma.toLowerCase(), luc);
        assertThat(r.getStatusCode().value()).isEqualTo(200);
        assertThat(r.getBody().status()).isEqualTo("processed");
        long visit = Long.parseLong(r.getBody().accessVisitId());
        assertThat(so("SELECT checkin_by FROM access_visits WHERE id = " + visit)).isEqualTo(deviceUserId);
        assertThat(chuoi("SELECT device_code FROM access_attempts WHERE access_visit_id = " + visit))
                .isEqualTo("DAH1017:" + SN);
        assertThat(chuoi("SELECT matched_by FROM face_device_persons WHERE device_id = " + deviceId
                + " AND device_person_id = 'p-a'")).isEqualTo("auto_custom_id");

        // T3: bridge gửi lại đúng sự kiện đó.
        var lai = gui(SN, "501", "p-a", ma, luc);
        assertThat(lai.getBody().status()).isEqualTo("duplicate");
        assertThat(lai.getBody().accessVisitId()).isEqualTo(String.valueOf(visit));
        assertThat(so("SELECT count(*) FROM face_device_events WHERE device_id = " + deviceId)).isEqualTo(1);

        // T7: nhận diện lần nữa (RecordID khác) trong 30 phút → CHK-05, không tạo lượt.
        var trung = gui(SN, "502", "p-a", ma, OffsetDateTime.now());
        assertThat(trung.getBody().status()).isEqualTo("duplicate");
        assertThat(trung.getBody().maLyDo()).isEqualTo("DUPLICATE_CHECKIN");
        assertThat(so("SELECT count(*) FROM access_visits WHERE tenant_id = " + TENANT + " AND customer_id = " + a))
                .isEqualTo(1);
        assertThat(so("SELECT count(*) FROM face_device_events WHERE device_id = " + deviceId)).as("nhật ký giữ cả hai")
                .isEqualTo(2);
    }

    @Test
    @DisplayName("T4 + T9: chưa ghép → unmapped (200, bridge đi tiếp); ghép tay → sự kiện được xử lý lại thành lượt vào")
    void chuaGhepRoiGhepTay() throws Exception {
        long b = khach("Hội viên B", "0909976002");
        goi(b, b1, "now() + interval '100 day'");

        var r = gui(SN, "601", "p-b", null, OffsetDateTime.now());
        assertThat(r.getStatusCode().value()).isEqualTo(200);
        assertThat(r.getBody().status()).isEqualTo("unmapped");

        dangNhap(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        assertThat(service.nguoiTrenMay(b1, deviceId, true)).singleElement()
                .satisfies(n -> assertThat(n.maNguoiTrenMay()).isEqualTo("p-b"));
        List<Long> canXuLy = service.ghep(deviceId, new KhuonMatViews.GhepNguoi("p-b", String.valueOf(b), null));
        assertThat(canXuLy).hasSize(1);
        Map<String, Long> kq = nhan.xuLyLai(TENANT, canXuLy, false, adminId);
        assertThat(kq).containsEntry("processed", 1L);
        assertThat(SecurityContextHolder.getContext().getAuthentication().getPrincipal())
                .as("phiên người bấm được trả lại").isInstanceOf(TenantUserPrincipal.class)
                .extracting(p -> ((TenantUserPrincipal) p).getUserId()).isEqualTo(adminId);
        assertThat(chuoi("SELECT status FROM face_device_events WHERE id = " + canXuLy.getFirst())).isEqualTo("processed");
        assertThat(so("SELECT count(*) FROM access_visits WHERE tenant_id = " + TENANT + " AND customer_id = " + b))
                .isEqualTo(1);

        KhuonMatViews.TrangSuKien nk = service.suKien(b1, null, null, null, null, null, null, 0, 50);
        assertThat(nk.items()).singleElement().satisfies(s -> {
            assertThat(s.trangThai()).isEqualTo("processed");
            assertThat(s.khachTen()).isEqualTo("Hội viên B");
        });
    }

    @Test
    @DisplayName("T6 + T8: gói hết hạn → denied có mã + thông báo lễ tân; sự kiện gửi bù 2 giờ → stale, không lượt")
    void tuChoiVaSuKienCu() throws Exception {
        long c = khach("Hội viên hết hạn", "0909976003");
        goi(c, b1, "now() - interval '2 day'");
        String ma = chuoi("SELECT customer_code FROM customers WHERE id = " + c);

        var r = gui(SN, "701", "p-c", ma, OffsetDateTime.now());
        assertThat(r.getBody().status()).isEqualTo("denied");
        assertThat(r.getBody().maLyDo()).isEqualTo("PACKAGE_EXPIRED");
        long a = Long.parseLong(r.getBody().accessAttemptId());
        assertThat(chuoi("SELECT device_code FROM access_attempts WHERE id = " + a)).isEqualTo("DAH1017:" + SN);
        assertThat(so("SELECT count(*) FROM notifications WHERE tenant_id = " + TENANT
                + " AND event_code = 'khuonmat.tu-choi' AND recipient_user_id <> " + deviceUserId)).isPositive();

        long d = khach("Hội viên gửi bù", "0909976004");
        goi(d, b1, "now() + interval '100 day'");
        String maD = chuoi("SELECT customer_code FROM customers WHERE id = " + d);
        var cu = gui(SN, "702", "p-d", maD, OffsetDateTime.now().minusHours(2), true);
        assertThat(cu.getBody().status()).isEqualTo("stale");
        assertThat(so("SELECT count(*) FROM access_visits WHERE tenant_id = " + TENANT + " AND customer_id = " + d))
                .isZero();

        // Quản lý xác minh rồi xử lý lại → ghi lượt.
        dangNhap(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        long ev = Long.parseLong(cu.getBody().eventId());
        assertThat(nhan.xuLyLai(service.kiemXuLyLai(ev), List.of(ev), true, adminId)).containsEntry("processed", 1L);
    }

    @Test
    @DisplayName("Nhân viên: lần đầu trong ngày = giờ vào, lần sau = giờ ra, gửi bù không theo thứ tự vẫn đúng; 1 phiên/ngày")
    void chamCongNhanVien() throws Exception {
        long nv = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_STAFF);
        String maNv = chuoi("SELECT employee_code FROM employees WHERE id = " + nv);
        LocalDate homQua = LocalDate.now(VN).minusDays(1);
        OffsetDateTime h8 = homQua.atTime(8, 0).atZone(VN).toOffsetDateTime();
        OffsetDateTime h12 = homQua.atTime(12, 0).atZone(VN).toOffsetDateTime();
        OffsetDateTime h17 = homQua.atTime(17, 30).atZone(VN).toOffsetDateTime();

        var vao = gui(SN, "801", "p-nv", maNv, h12, true);
        assertThat(vao.getBody().status()).as("chấm công không áp ngưỡng sự kiện cũ").isEqualTo("processed");
        long cc = Long.parseLong(vao.getBody().attendanceId());
        gui(SN, "802", "p-nv", maNv, h17, true);
        gui(SN, "803", "p-nv", maNv, h8, true); // đến muộn nhất nhưng là lần sớm nhất

        assertThat(so("SELECT count(*) FROM employee_attendance WHERE tenant_id = " + TENANT + " AND employee_id = " + nv))
                .isEqualTo(1);
        assertThat(so("SELECT extract(epoch from clock_in_at)::bigint FROM employee_attendance WHERE id = " + cc))
                .isEqualTo(h8.toEpochSecond());
        assertThat(so("SELECT extract(epoch from clock_out_at)::bigint FROM employee_attendance WHERE id = " + cc))
                .isEqualTo(h17.toEpochSecond());
        assertThat(chuoi("SELECT source FROM employee_attendance WHERE id = " + cc)).isEqualTo("face_device");
        assertThat(so("SELECT count(*) FROM access_visits WHERE tenant_id = " + TENANT)).as("nhân viên không tạo lượt")
                .isZero();

        // Hôm nay chỉ quét một lần → phiên mở; hôm sau phiên mới, phiên cũ đóng có ghi chú thiếu giờ ra.
        OffsetDateTime homNay = LocalDate.now(VN).atTime(0, 30).atZone(VN).toOffsetDateTime();
        var moi = gui(SN, "804", "p-nv", maNv, homNay, true);
        assertThat(moi.getBody().status()).isEqualTo("processed");
        assertThat(so("SELECT count(*) FROM employee_attendance WHERE tenant_id = " + TENANT + " AND employee_id = " + nv))
                .isEqualTo(2);
    }

    @Test
    @DisplayName("T11: tài khoản máy mất CHECKIN_PERFORM → 200 error có lý do, không lượt; cấp lại rồi xử lý lại được")
    void thieuQuyen() throws Exception {
        long e = khach("Hội viên E", "0909976005");
        goi(e, b1, "now() + interval '100 day'");
        String ma = chuoi("SELECT customer_code FROM customers WHERE id = " + e);
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("DELETE FROM app_role_permissions WHERE tenant_id = " + TENANT
                    + " AND role_id = (SELECT id FROM app_roles WHERE tenant_id = " + TENANT + " AND code = 'THIET_BI')");
        }
        var r = gui(SN, "901", "p-e", ma, OffsetDateTime.now());
        assertThat(r.getStatusCode().value()).isEqualTo(200);
        assertThat(r.getBody().status()).isEqualTo("error");
        assertThat(r.getBody().thongBao()).contains("PERMISSION_DENIED");
        assertThat(so("SELECT count(*) FROM access_visits WHERE tenant_id = " + TENANT)).isZero();

        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("INSERT INTO app_role_permissions (tenant_id, role_id, permission_id) SELECT " + TENANT
                    + ", r.id, p.id FROM app_roles r, permissions p WHERE r.tenant_id = " + TENANT
                    + " AND r.code = 'THIET_BI' AND p.code = 'CHECKIN_PERFORM'");
        }
        long ev = Long.parseLong(r.getBody().eventId());
        assertThat(nhan.xuLyLai(TENANT, List.of(ev), false, null)).containsEntry("processed", 1L);
    }

    @Test
    @DisplayName("device.online (máy kết nối / heartbeat) → máy 'đang kết nối' khi chưa có ai quét; lost rồi online lại")
    void trangThaiKetNoi() throws Exception {
        assertThat(so("SELECT count(*) FROM face_devices WHERE id = " + deviceId + " AND online IS NULL"
                + " AND last_seen_at IS NULL")).as("vừa khai báo: chưa thấy tín hiệu").isEqualTo(1);

        var r = nhan.nhan(null, ("{\"type\":\"device.online\",\"device_sn\":\"" + SN
                + "\",\"ip\":\"192.168.1.183\",\"at\":\"2026-11-17T03:34:55+00:00\"}").getBytes(StandardCharsets.UTF_8));
        assertThat(r.getBody().status()).isEqualTo("processed");
        assertThat(r.getBody().thongBao()).contains("192.168.1.183");
        assertThat(so("SELECT count(*) FROM face_devices WHERE id = " + deviceId + " AND online"
                + " AND last_seen_at > now() - interval '1 minute'")).isEqualTo(1);

        nhan.nhan("device.lost", ("{\"device_sn\":\"" + SN + "\",\"silent_seconds\":200,\"ip\":\"x\"}")
                .getBytes(StandardCharsets.UTF_8));
        assertThat(so("SELECT count(*) FROM face_devices WHERE id = " + deviceId + " AND NOT online")).isEqualTo(1);

        nhan.nhan("device.online", ("{\"device_sn\":\"" + SN + "\"}").getBytes(StandardCharsets.UTF_8));
        assertThat(so("SELECT count(*) FROM face_devices WHERE id = " + deviceId + " AND online")).isEqualTo(1);

        var khac = nhan.nhan(null, "{\"type\":\"device.online\",\"device_sn\":\"999999\"}"
                .getBytes(StandardCharsets.UTF_8));
        assertThat(khac.getBody().status()).as("máy chưa khai báo").isEqualTo("ignored");
    }

    @Test
    @DisplayName("Device model: defaults to DAH1017, Hikvision can be chosen on create / edit, unknown model is rejected")
    void deviceModel() throws Exception {
        dangNhap(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        assertThat(service.dsThietBi(b1).stream().filter(m -> m.id().equals(String.valueOf(deviceId)))
                .findFirst().orElseThrow().model()).isEqualTo("DAH1017");
        KhuonMatViews.ThietBi hik = service.taoThietBi(new KhuonMatViews.LuuThietBi("976HIK", "DS-K1T670", "Cửa Hikvision",
                String.valueOf(b1), "both", null, 600, true));
        assertThat(hik.model()).isEqualTo("DS-K1T670");
        KhuonMatViews.ThietBi sua = service.suaThietBi(deviceId, new KhuonMatViews.LuuThietBi(null, "DS-K1T670", null,
                null, null, null, null, null));
        assertThat(sua.model()).isEqualTo("DS-K1T670");
        assertThatThrownBy(() -> service.suaThietBi(deviceId, new KhuonMatViews.LuuThietBi(null, "ABC123", null,
                null, null, null, null, null)))
                .isInstanceOfSatisfying(vn.vfl.crm.exception.ProblemException.class,
                        e -> assertThat(e.getMessage()).contains("Loại máy"));
    }

    @Test
    @DisplayName("người lạ / máy không xác thực → ignored, vẫn có trong nhật ký")
    void boQua() throws Exception {
        var r = nhan.nhan(null, than(SN, "950", "p-x", null, OffsetDateTime.now(), false, "1", "0"));
        assertThat(r.getBody().status()).isEqualTo("ignored");
        var r2 = nhan.nhan(null, than(SN, "951", null, null, OffsetDateTime.now(), false, "0", "1"));
        assertThat(r2.getBody().status()).isEqualTo("ignored");
        assertThat(so("SELECT count(*) FROM face_device_events WHERE device_id = " + deviceId + " AND status = 'ignored'"))
                .isEqualTo(2);
    }

    @Test
    @DisplayName("Similarity is not checked: device accepted → processed even below the device threshold or with no similarity (Hikvision)")
    void similarityNotChecked() throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.execute("UPDATE face_devices SET min_similarity = 99 WHERE id = " + deviceId);
        }
        long a = khach("Hội viên S", "0909976051");
        long b = khach("Hội viên H", "0909976052");
        goi(a, b1, "now() + interval '100 day'");
        goi(b, b1, "now() + interval '100 day'");

        // Similarity 91 < threshold 99.
        var r = gui(SN, "961", "p-s", chuoi("SELECT customer_code FROM customers WHERE id = " + a),
                OffsetDateTime.now().minusSeconds(5));
        assertThat(r.getBody().status()).isEqualTo("processed");

        // No similarity at all (Hikvision over ISUP).
        var body = (com.fasterxml.jackson.databind.node.ObjectNode) json.readTree(than(SN, "962", "p-h",
                chuoi("SELECT customer_code FROM customers WHERE id = " + b), OffsetDateTime.now().minusSeconds(5),
                false, "0", "1"));
        ((com.fasterxml.jackson.databind.node.ObjectNode) body.get("event")).remove("similarity");
        var r2 = nhan.nhan("attendance.recognized", json.writeValueAsBytes(body));
        assertThat(r2.getBody().status()).isEqualTo("processed");
    }

    @Test
    @DisplayName("V61+V62: hồ sơ (ảnh + đồng ý) → bridge lấy EditPerson ảnh chính → ghép crm_register; máy mới đẩy lại; rút đồng ý → xoá ảnh + DelPerson")
    void hoSoKhuonMat() throws Exception {
        long a = khach("Đỗ Hội Viên", "0909976010");
        String ma = chuoi("SELECT customer_code FROM customers WHERE id = " + a);
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            st.executeUpdate("UPDATE customers SET date_of_birth = '1995-03-08', gender = 'female' WHERE id = " + a);
        }
        String k = String.valueOf(a);
        List<String> mot = List.of(String.valueOf(deviceId));
        dangNhap(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));

        // Không đồng ý / ảnh quá nhỏ / không phải JPEG → chặn, không ghi gì.
        assertThatThrownBy(() -> hoSo.luu(new KhuonMatViews.DangKyHoSo(k, null, List.of(jpeg(480, 640)), 1, false, mot)))
                .hasMessageContaining("đồng ý");
        assertThatThrownBy(() -> hoSo.luu(new KhuonMatViews.DangKyHoSo(k, null, List.of(jpeg(120, 160)), 1, true, mot)))
                .hasMessageContaining("quá nhỏ");
        assertThatThrownBy(() -> hoSo.luu(new KhuonMatViews.DangKyHoSo(k, null, List.of(java.util.Base64.getEncoder()
                .encodeToString("khong phai anh".getBytes(StandardCharsets.UTF_8))), 1, true, mot)))
                .hasMessageContaining("JPEG");
        assertThat(so("SELECT count(*) FROM face_profiles WHERE tenant_id = " + TENANT)).isZero();

        // Đăng ký 3 ảnh, ảnh chính #2; đăng ký lại ngay → lệnh cũ còn chờ bị thay, vẫn một hồ sơ.
        List<String> ba = List.of("data:image/jpeg;base64," + jpeg(480, 640), jpeg(400, 600), jpeg(480, 640));
        KhuonMatViews.HoSoKhuonMat h0 = hoSo.luu(new KhuonMatViews.DangKyHoSo(k, null, ba, 2, true, mot));
        assertThat(h0.trangThai()).isEqualTo("active");
        assertThat(h0.soAnh()).isEqualTo(3);
        assertThat(h0.ma()).isEqualTo(ma);
        assertThat(h0.trenMay()).singleElement().satisfies(m -> assertThat(m.trangThai()).isEqualTo("pending"));
        long hoSoId = Long.parseLong(hoSo.luu(new KhuonMatViews.DangKyHoSo(k, null, ba, 2, true, mot)).id());
        assertThat(hoSo.ds(b1, null, null, null)).as("registered at club 1").hasSize(1);
        assertThat(hoSo.ds(world.branch2(TENANT), null, null, null)).as("club 2 has no device with this profile").isEmpty();
        assertThat(hoSo.ds(null, null, null, null)).as("all clubs").hasSize(1);
        assertThat(so("SELECT count(*) FROM face_profiles WHERE tenant_id = " + TENANT)).isEqualTo(1);
        assertThat(so("SELECT count(*) FROM face_device_commands WHERE tenant_id = " + TENANT + " AND status = 'cancelled'"))
                .isEqualTo(1);
        assertThat(hoSo.anhChinh(hoSoId)).isEqualTo(java.util.Base64.getDecoder().decode(ba.get(1)));

        // Bridge (không phiên) lấy lệnh: EditPerson, ảnh chính.
        SecurityContextHolder.clearContext();
        var may = nhan.traMay(SN);
        var lay = lenh.lay(may, 3);
        assertThat(lay).singleElement().satisfies(x -> {
            assertThat(x.operator()).isEqualTo("EditPerson");
            assertThat(x.info()).containsEntry("customId", ma).containsEntry("name", "Do Hoi Vien")
                    .as("ngày sinh / SĐT / giới tính lên máy").containsEntry("birthday", "1995-03-08")
                    .containsEntry("telnum1", "0909976010").containsEntry("gender", 1);
            assertThat((String) x.info().get("pic")).isEqualTo("data:image/jpeg;base64," + ba.get(1));
        });
        assertThat(lenh.lay(may, 3)).as("đã sent — chưa quá hạn thì không trả lại").isEmpty();
        long l1 = Long.parseLong(lay.getFirst().id());
        assertThat(lenh.ketQua(may, l1, true, "200", "ok", "713")).isEqualTo("done");
        assertThat(lenh.ketQua(may, l1, true, "200", "ok", "713")).as("đã xong — bỏ qua").isNull();
        assertThat(chuoi("SELECT matched_by FROM face_device_persons WHERE device_id = " + deviceId
                + " AND device_person_id = '713'")).isEqualTo("crm_register");

        // Đăng ký lại, máy báo 464 → failed (ảnh không trích được mặt).
        dangNhap(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        hoSo.luu(new KhuonMatViews.DangKyHoSo(k, null, ba, 1, true, mot));
        SecurityContextHolder.clearContext();
        long l2 = Long.parseLong(lenh.lay(may, 3).getFirst().id());
        assertThat(lenh.ketQua(may, l2, false, "464", "Get pic Person Feature err, please change a pic", "713"))
                .isEqualTo("failed");

        // Máy thứ hai cùng CLB: đẩy lại hồ sơ đã có trên máy kia; bấm lần nữa không xếp trùng.
        dangNhap(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        long may2 = Long.parseLong(service.taoThietBi(new KhuonMatViews.LuuThietBi("976001", null, "Cửa sau",
                String.valueOf(b1), "both", null, 600, true)).id());
        assertThat(hoSo.dayLenMay(may2)).isEqualTo(1);
        assertThat(hoSo.dayLenMay(may2)).isZero();

        // Rút đồng ý: ảnh xoá, lệnh chờ ở máy 2 huỷ, máy 1 (đã có người này) nhận DelPerson.
        KhuonMatViews.HoSoKhuonMat rut = hoSo.rutDongY(hoSoId);
        assertThat(rut.trangThai()).isEqualTo("revoked");
        assertThat(rut.soAnh()).isZero();
        assertThat(so("SELECT count(*) FROM face_profile_photos WHERE tenant_id = " + TENANT)).isZero();
        assertThat(chuoi("SELECT status FROM face_device_commands WHERE device_id = " + may2 + " ORDER BY id DESC LIMIT 1"))
                .isEqualTo("cancelled");
        assertThatThrownBy(() -> hoSo.anhChinh(hoSoId)).hasMessageContaining("không có ảnh");
        assertThatThrownBy(() -> hoSo.rutDongY(hoSoId)).hasMessageContaining("đã rút");

        SecurityContextHolder.clearContext();
        var xoa = lenh.lay(may, 3);
        assertThat(xoa).singleElement().satisfies(x -> {
            assertThat(x.operator()).isEqualTo("DelPerson");
            assertThat(x.info()).containsOnlyKeys("customId").containsEntry("customId", ma);
        });
        // Máy không còn người đó → vẫn tính là xong; ghép cũ bị gỡ.
        assertThat(lenh.ketQua(may, Long.parseLong(xoa.getFirst().id()), false, "464",
                "can't find customId's person", null)).isEqualTo("done");
        assertThat(so("SELECT count(*) FROM face_device_persons WHERE device_id = " + deviceId)).isZero();

        dangNhap(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        assertThat(service.dsDangKy(b1, deviceId, null)).extracting(KhuonMatViews.LenhDangKy::lenh)
                .first().isEqualTo("delete_person");
        assertThat(hoSo.ds(b1, "hội viên", a, null)).singleElement().satisfies(x -> {
            assertThat(x.trangThai()).isEqualTo("revoked");
            assertThat(x.trenMay()).extracting(KhuonMatViews.HoSoTrenMay::lenh).containsExactly("delete_person");
        });
    }

    @Test
    @DisplayName("V70: chụp bằng máy — lưu hồ sơ + đồng ý không ảnh, bridge nhận CaptureFace, ảnh máy gửi về thành ảnh hồ sơ")
    void captureOnDevice() throws Exception {
        long a = khach("Chụp Trên Máy", "0909976030");
        String ma = chuoi("SELECT customer_code FROM customers WHERE id = " + a);
        String k = String.valueOf(a);
        String may1 = String.valueOf(deviceId);
        dangNhap(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));

        assertThatThrownBy(() -> hoSo.luu(new KhuonMatViews.DangKyHoSo(k, null, List.of(jpeg(480, 640)), 1, true,
                List.of(), may1))).as("chụp bằng máy thì không gửi kèm ảnh").hasMessageContaining("không gửi kèm ảnh");

        KhuonMatViews.HoSoKhuonMat h = hoSo.luu(new KhuonMatViews.DangKyHoSo(k, null, List.of(), null, true,
                List.of(), may1));
        assertThat(h.trangThai()).isEqualTo("active");
        assertThat(h.soAnh()).isZero();
        assertThat(h.trenMay()).singleElement().satisfies(m -> assertThat(m.lenh()).isEqualTo("capture_face"));

        SecurityContextHolder.clearContext();
        var may = nhan.traMay(SN);
        var lay = lenh.lay(may, 3);
        assertThat(lay).singleElement().satisfies(x -> {
            assertThat(x.operator()).isEqualTo("CaptureFace");
            assertThat(x.info()).containsEntry("customId", ma).doesNotContainKey("pic");
        });
        long id = Long.parseLong(lay.getFirst().id());
        String photo = jpeg(120, 160); // Dahahi: the device's own 120×160 face crop (Hikvision sends more)
        assertThat(lenh.ketQua(may, id, true, "200", "ok", "CUS7413", photo)).isEqualTo("done");

        assertThat(so("SELECT count(*) FROM face_profile_photos WHERE tenant_id = " + TENANT
                + " AND profile_id = " + h.id())).isEqualTo(1);
        assertThat(so("SELECT count(*) FROM face_device_commands WHERE id = " + id
                + " AND command = 'upsert_person' AND photo IS NOT NULL")).as("thành lệnh đăng ký thường").isEqualTo(1);
        assertThat(so("SELECT count(*) FROM face_device_persons WHERE device_id = " + deviceId
                + " AND device_person_id = 'CUS7413' AND customer_id = " + a + " AND matched_by = 'crm_register'"))
                .isEqualTo(1);

        // Máy chụp lỗi → lệnh failed, hồ sơ giữ nguyên (không ảnh).
        dangNhap(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        assertThat(hoSo.anhChinh(Long.parseLong(h.id()))).isEqualTo(java.util.Base64.getDecoder().decode(photo));
        long b = khach("Chụp Lỗi", "0909976031");
        KhuonMatViews.HoSoKhuonMat h2 = hoSo.luu(new KhuonMatViews.DangKyHoSo(String.valueOf(b), null, List.of(), null,
                true, List.of(), may1));
        SecurityContextHolder.clearContext();
        long id2 = Long.parseLong(lenh.lay(may, 3).getFirst().id());
        assertThat(lenh.ketQua(may, id2, false, "timeout", "Khong chup duoc", null, null)).isEqualTo("failed");
        assertThat(so("SELECT count(*) FROM face_profile_photos WHERE profile_id = " + h2.id())).isZero();

        // Device photo below the 100 px minimum: the command fails, nothing is stored.
        dangNhap(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        long c = khach("Chụp Ảnh Bé", "0909976032");
        KhuonMatViews.HoSoKhuonMat h3 = hoSo.luu(new KhuonMatViews.DangKyHoSo(String.valueOf(c), null, List.of(), null,
                true, List.of(), may1));
        SecurityContextHolder.clearContext();
        long id3 = Long.parseLong(lenh.lay(may, 3).getFirst().id());
        assertThat(lenh.ketQua(may, id3, true, "200", "ok", "CUS7414", jpeg(60, 80))).isEqualTo("failed");
        assertThat(so("SELECT count(*) FROM face_profile_photos WHERE profile_id = " + h3.id())).isZero();
    }

    @Test
    @DisplayName("17/11: lễ tân (chỉ CHECKIN_PERFORM) đăng ký mặt + xem nhật ký HỘI VIÊN; không đụng được nhân viên / máy chấm công")
    void leTanChiLamHoiVien() throws Exception {
        long a = khach("Lễ Tân Đăng Ký", "0909976020");
        long nv = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_STAFF);
        dangNhap(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        long mayNv = Long.parseLong(service.taoThietBi(new KhuonMatViews.LuuThietBi("976002", null, "Máy chấm công",
                String.valueOf(b1), "staff_attendance", null, 600, true)).id());
        // Vai trò STAFF chỉ giữ đúng CHECKIN_PERFORM.
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            long role = world.roleId(TENANT, CustomerScopeFixtures.ROLE_STAFF);
            st.executeUpdate("DELETE FROM app_role_permissions WHERE tenant_id = " + TENANT + " AND role_id = " + role);
            st.executeUpdate("INSERT INTO app_role_permissions (tenant_id, role_id, permission_id) SELECT " + TENANT
                    + ", " + role + ", p.id FROM permissions p WHERE p.code = 'CHECKIN_PERFORM'");
        }
        dangNhap(world.principal(TENANT, CustomerScopeFixtures.ROLE_STAFF, b1));

        // Máy: phạm vi hội viên chỉ ra máy cho hội viên (both), không ra máy chấm công; không phạm vi → không thấy gì.
        assertThat(service.dsThietBi(b1, true)).extracting(KhuonMatViews.ThietBi::id)
                .containsExactly(String.valueOf(deviceId));
        assertThat(service.dsThietBi(b1)).isEmpty();

        // Tìm người: chỉ khách; không phạm vi → 403.
        assertThat(service.ungVien("Lễ Tân", b1, "hoi-vien")).extracting(KhuonMatViews.UngVienGhep::loai)
                .containsOnly("khach");
        assertThatThrownBy(() -> service.ungVien("Lễ Tân", b1, null)).hasMessageContaining("không có quyền");

        // Đăng ký mặt hội viên trên máy cho hội viên: được. Nhân viên / máy chấm công: bị chặn.
        List<String> anh = List.of(jpeg(480, 640));
        KhuonMatViews.HoSoKhuonMat h = hoSo.luu(new KhuonMatViews.DangKyHoSo(String.valueOf(a), null, anh, 1, true,
                List.of(String.valueOf(deviceId))));
        assertThat(h.trangThai()).isEqualTo("active");
        assertThatThrownBy(() -> hoSo.luu(new KhuonMatViews.DangKyHoSo(null, String.valueOf(nv), anh, 1, true, List.of())))
                .hasMessageContaining("không có quyền");
        assertThatThrownBy(() -> hoSo.luu(new KhuonMatViews.DangKyHoSo(String.valueOf(a), null, anh, 1, true,
                List.of(String.valueOf(mayNv))))).hasMessageContaining("chỉ chấm công nhân viên");

        // Danh sách hồ sơ: phạm vi hội viên thấy hồ sơ khách; không phạm vi → rỗng. Ảnh xem được.
        assertThat(hoSo.ds(b1, null, null, null, "hoi-vien")).extracting(KhuonMatViews.HoSoKhuonMat::id)
                .containsExactly(h.id());
        assertThat(hoSo.ds(b1, null, null, null)).isEmpty();
        assertThat(hoSo.anhChinh(Long.parseLong(h.id()))).isNotEmpty();

        // Nhật ký: lọc hội viên được (trang rỗng hợp lệ); lọc nhân viên / tất cả → không có CLB nào → rỗng.
        assertThat(service.suKien(b1, null, null, "khach", null, null, null, 0, 50)).isNotNull();
        assertThat(service.suKien(b1, null, null, "nhan-vien", null, null, null, 0, 50).items()).isEmpty();

        // Rút đồng ý hồ sơ khách: được.
        assertThat(hoSo.rutDongY(Long.parseLong(h.id())).trangThai()).isEqualTo("revoked");

        // Hồ sơ nhân viên do quản trị đăng ký: lễ tân không xem / rút được.
        dangNhap(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        long hNv = Long.parseLong(hoSo.luu(new KhuonMatViews.DangKyHoSo(null, String.valueOf(nv), anh, 1, true,
                List.of(String.valueOf(mayNv)))).id());
        dangNhap(world.principal(TENANT, CustomerScopeFixtures.ROLE_STAFF, b1));
        assertThatThrownBy(() -> hoSo.anhChinh(hNv)).hasMessageContaining("không có quyền");
        assertThatThrownBy(() -> hoSo.rutDongY(hNv)).hasMessageContaining("không có quyền");
        assertThat(hoSo.ds(b1, null, null, null, "hoi-vien")).extracting(KhuonMatViews.HoSoKhuonMat::id)
                .doesNotContain(String.valueOf(hNv));
    }

    // ═══════════════════════════════ Dựng dữ liệu ═══════════════════════════════

    /** JPEG xám w×h (base64) — đủ để CRM kiểm định dạng / kích thước; máy thật mới trích được khuôn mặt. */
    private static String jpeg(int w, int h) throws Exception {
        var im = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
        var out = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(im, "jpg", out);
        return java.util.Base64.getEncoder().encodeToString(out.toByteArray());
    }

    private ResponseEntity<KhuonMatViews.KetQuaNhan> gui(String sn, String recordId, String personId, String customId,
                                                         OffsetDateTime luc) throws Exception {
        return gui(sn, recordId, personId, customId, luc, false);
    }

    private ResponseEntity<KhuonMatViews.KetQuaNhan> gui(String sn, String recordId, String personId, String customId,
                                                         OffsetDateTime luc, boolean guiBu) throws Exception {
        return nhan.nhan("attendance.recognized", than(sn, recordId, personId, customId, luc, guiBu, "0", "1"));
    }

    private byte[] than(String sn, String recordId, String personId, String customId, OffsetDateTime luc,
                        boolean guiBu, String personType, String verify) throws Exception {
        Map<String, Object> ev = new LinkedHashMap<>();
        ev.put("id", ++soBanGhi);
        ev.put("device_sn", sn);
        ev.put("event_type", "RecPush");
        ev.put("record_id", recordId);
        ev.put("person_id", personId);
        ev.put("person_name", personId == null ? null : "Tên " + personId);
        ev.put("custom_id", customId);
        ev.put("person_type", personType);
        ev.put("verify_status", verify);
        ev.put("similarity", 91.0);
        ev.put("direction", "entr");
        ev.put("event_time", luc.atZoneSameInstant(VN).toOffsetDateTime().withNano(0).toString());
        ev.put("is_resend", guiBu);
        return json.writeValueAsString(Map.of("type", "attendance.recognized", "event", ev))
                .getBytes(StandardCharsets.UTF_8);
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

    private void goi(long khach, long clb, String hetHan) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            String so = "FD976-" + (++soDon);
            long don = mot(st, "INSERT INTO orders (tenant_id, order_no, branch_id, customer_id, channel, status, currency,"
                    + " created_by) VALUES (" + TENANT + ", '" + so + "', " + clb + ", " + khach
                    + ", 'contract', 'confirmed', 'VND', " + adminId + ") RETURNING id");
            long dong = mot(st, "INSERT INTO order_items (tenant_id, order_id, line_no, product_version_id,"
                    + " description_snapshot, quantity, unit_price_gross, discount_rate, discount_amount, tax_rate,"
                    + " gross_amount, tax_amount, net_amount) VALUES (" + TENANT + ", " + don + ", 1, " + pv
                    + ", 'Gym 12 tháng', 1, 1000000, 0, 0, 0, 1000000, 0, 1000000) RETURNING id");
            long goi = mot(st, "INSERT INTO memberships (tenant_id, membership_no, order_item_id, status, activated_at,"
                    + " valid_from, valid_until, max_participants_snapshot, activation_payment_ratio_snapshot,"
                    + " cancel_cutoff_minutes_snapshot, deduct_late_cancel_snapshot, deduct_no_show_snapshot) VALUES ("
                    + TENANT + ", '" + so + "', " + dong + ", 'active', now() - interval '100 day',"
                    + " now() - interval '100 day', " + hetHan + ", 1, 1, 0, false, false) RETURNING id");
            st.executeUpdate("INSERT INTO membership_branch_access (tenant_id, membership_id, branch_id) VALUES ("
                    + TENANT + ", " + goi + ", " + clb + ")");
            long ghe = mot(st, "INSERT INTO membership_participants (tenant_id, membership_id, customer_id, is_bearer,"
                    + " valid_from, created_at, updated_at) VALUES (" + TENANT + ", " + goi + ", " + khach
                    + ", false, now() - interval '100 day', now(), now()) RETURNING id");
            st.executeUpdate("INSERT INTO membership_entitlements (tenant_id, membership_id, participant_id,"
                    + " service_type_id, usage_kind, is_unlimited, initial_units_snapshot) VALUES (" + TENANT + ", "
                    + goi + ", " + ghe + ", " + dichVu + ", 'access', true, null)");
        }
    }

    private void nguCanh(Statement st) throws Exception {
        st.execute("SELECT set_config('crm.tenant_id', '" + TENANT + "', false)");
        st.execute("SELECT set_config('crm.user_id', '" + adminId + "', false)");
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
