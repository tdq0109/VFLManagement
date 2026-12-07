package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import vn.vfl.crm.dto.lichpt.LichPtViews;
import vn.vfl.crm.dto.lopnhom.LopNhomViews;
import vn.vfl.crm.service.lichpt.LichPtService;
import vn.vfl.crm.service.lopnhom.LopNhomService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * API Mini App qua đúng chuỗi filter: đăng nhập thử, hội viên đặt / đổi / huỷ gói của mình, không đụng được
 * gói và buổi của người khác, HLV xác nhận, token ứng dụng không gọi được API CRM.
 */
@RequiresTestDatabase
@TestPropertySource(properties = {
        "app.ung-dung.tenant=t996",
        "app.ung-dung.tai-khoan=staff-996",
        "app.ung-dung.ma-dang-nhap-thu=ma-thu-chi-dung-trong-test-0123456789"})
@DisplayName("Mini App — lịch PT cho hội viên và HLV")
class UngDungLichPtIT {

    private static final long T = 996L;
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final String MA = "ma-thu-chi-dung-trong-test-0123456789";

    @Autowired private TenantFixtures tenants;
    @Autowired private WebApplicationContext web;
    @Autowired private LichPtService lichPt;
    @Autowired private LopNhomService lopNhom;

    private MockMvc mvc;
    private CustomerScopeFixtures world;
    private long admin;
    private long b1;
    private long khach;
    private long hlv;
    private long dichVu;
    private long pv;
    private int soDon;

    @BeforeEach
    void prepare() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(web)
                .addFilters(web.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        don();
        world.seedWorld(T, "t996");
        world.grantAllPermissions(T, CustomerScopeFixtures.ROLE_ADMIN);
        admin = world.userId(T, CustomerScopeFixtures.ROLE_ADMIN);
        b1 = world.branch1(T);
        khach = world.customerAtB1(T);
        hlv = world.employeeId(T, CustomerScopeFixtures.ROLE_COACH);
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            quyen(st, CustomerScopeFixtures.ROLE_STAFF, "'BOOKING_VIEW','BOOKING_CREATE','BOOKING_RESCHEDULE','BOOKING_CANCEL'");
            quyen(st, CustomerScopeFixtures.ROLE_COACH, "'BOOKING_VIEW'");
            st.executeUpdate("UPDATE customers SET phone = '+84 901 234 567' WHERE id = " + khach);
            st.executeUpdate("UPDATE customers SET phone = '0907654321' WHERE id = " + world.customerAtB2(T));
            st.executeUpdate("UPDATE employees SET phone = '0911111111' WHERE id = " + hlv);
            dichVu = mot(st, "INSERT INTO service_types (tenant_id, code, name, is_active, created_at, updated_at)"
                    + " VALUES (" + T + ", 'PT', 'Personal Training', true, now(), now()) RETURNING id");
            long sp = mot(st, "INSERT INTO products (tenant_id, code, name, product_type, revenue_category)"
                    + " VALUES (" + T + ", 'PT-996', 'PT', 'membership', 'PT') RETURNING id");
            pv = mot(st, "INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from,"
                    + " list_price_gross, tax_rate, duration_months, duration_days) VALUES (" + T + ", " + sp
                    + ", 1, now() - interval '400 day', 1000000, 0, 12, 0) RETURNING id");
        }
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        don();
    }

    @Test
    @DisplayName("Hội viên đặt, đổi, huỷ; HLV thấy và xác nhận")
    void luongChinh() throws Exception {
        long[] g = goi("PT 10 buổi", "active", "now() + interval '30 day'", 10);
        LocalDate mai = LocalDate.now(VN).plusDays(1);
        String hv = dangNhap("0901234567", "hoi-vien");

        // Ngày HLV chưa xếp ca: hội viên không tự đặt được.
        assertThat(goiApi(post("/api/v1/ung-dung/pt"), hv, datLich(g, mai, "09:00"))).startsWith("409");
        xepCa(mai);

        assertThat(goiApi(get("/api/v1/ung-dung/toi"), hv, null)).startsWith("200").contains("PT 10 buổi")
                .doesNotContain("901 234");
        String dat = goiApi(post("/api/v1/ung-dung/pt"), hv, datLich(g, mai, "09:00"));
        assertThat(dat).startsWith("200").contains("\"pending\"").contains("\"huy\"").doesNotContain("khachTen");
        String id = lay(dat, "id");
        assertThat(goiApi(post("/api/v1/ung-dung/pt/" + id + "/doi-lich"), hv,
                "{\"batDau\":\"" + mai + "T10:00:00+07:00\"}")).startsWith("200");

        String pt = dangNhap("0911111111", "hlv");
        assertThat(goiApi(get("/api/v1/ung-dung/hlv/lich?tuNgay=" + mai + "&denNgay=" + mai), pt, null))
                .startsWith("200").contains("khachTen").contains("xac-nhan");
        assertThat(goiApi(post("/api/v1/ung-dung/hlv/pt/" + id + "/xac-nhan"), pt, null))
                .startsWith("200").contains("\"confirmed\"");

        String huy = goiApi(post("/api/v1/ung-dung/pt/" + id + "/huy"), hv, "{}");
        assertThat(huy).startsWith("200").contains("\"cancelled\"");
        assertThat(so("SELECT count(*) FROM bookings WHERE id = " + id + " AND status = 'cancelled'")).isEqualTo(1);
    }

    @Test
    @DisplayName("Customer confirms a completed session once and rates it; the coach sees no rating")
    void confirmAttendance() throws Exception {
        long[] g = goi("PT 10 buổi", "active", "now() + interval '30 day'", 10);
        LocalDate tomorrow = LocalDate.now(VN).plusDays(1);
        xepCa(tomorrow);
        String member = dangNhap("0901234567", "hoi-vien");
        String id = lay(goiApi(post("/api/v1/ung-dung/pt"), member, datLich(g, tomorrow, "09:00")), "id");
        String url = "/api/v1/ung-dung/pt/" + id + "/confirm-attendance";
        String body = "{\"sessionRating\":4,\"coachRating\":5,\"comment\":\"Tốt\"}";

        assertThat(goiApi(post(url), member, body)).as("not completed yet").startsWith("409");
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            st.executeUpdate("UPDATE bookings SET status = 'completed', reserved_units = 0,"
                    + " checked_in_at = now(), completed_at = now() WHERE id = " + id);
        }
        assertThat(goiApi(get("/api/v1/ung-dung/pt"), member, null)).contains("\"canConfirm\":true");

        String coach = dangNhap("0911111111", "hlv");
        assertThat(goiApi(post(url), coach, body)).as("a coach cannot confirm for the member").startsWith("403");
        assertThat(goiApi(post(url), member, "{\"coachRating\":6}")).startsWith("400");
        assertThat(goiApi(post(url), member, body)).startsWith("200");
        assertThat(goiApi(post(url), member, body)).as("only once").startsWith("409");

        assertThat(goiApi(get("/api/v1/ung-dung/pt"), member, null))
                .contains("customerConfirmedAt").contains("\"canConfirm\":false");
        assertThat(goiApi(get("/api/v1/ung-dung/hlv/lich?tuNgay=" + tomorrow + "&denNgay=" + tomorrow), coach, null))
                .contains("customerConfirmedAt").doesNotContain("Rating").doesNotContain("Tốt");
        assertThat(so("SELECT count(*) FROM pt_session_reviews WHERE booking_id = " + id
                + " AND session_rating = 4 AND coach_rating = 5")).isEqualTo(1);
    }

    @Test
    @DisplayName("Không đụng được gói / buổi của người khác; sai vai trò và sai token bị chặn")
    void chanNguoiKhac() throws Exception {
        long[] g = goi("PT 10 buổi", "active", "now() + interval '30 day'", 10);
        LocalDate mai = LocalDate.now(VN).plusDays(1);
        xepCa(mai);
        String chu = dangNhap("0901234567", "hoi-vien");
        String id = lay(goiApi(post("/api/v1/ung-dung/pt"), chu, datLich(g, mai, "09:00")), "id");

        String khac = dangNhap("0907654321", "hoi-vien");
        assertThat(goiApi(post("/api/v1/ung-dung/pt"), khac, datLich(g, mai, "14:00"))).startsWith("404");
        assertThat(goiApi(post("/api/v1/ung-dung/pt/" + id + "/huy"), khac, "{}")).startsWith("404");
        assertThat(goiApi(post("/api/v1/ung-dung/pt/" + id + "/doi-lich"), khac,
                "{\"batDau\":\"" + mai + "T15:00:00+07:00\"}")).startsWith("404");
        assertThat(goiApi(get("/api/v1/ung-dung/pt"), khac, null)).isEqualTo("200 []");
        assertThat(goiApi(post("/api/v1/ung-dung/hlv/pt/" + id + "/xac-nhan"), chu, null)).startsWith("403");

        // Token ứng dụng không gọi được API CRM; không token / token rác không vào được ứng dụng.
        assertThat(goiApi(get("/api/v1/lich-pt/danh-muc"), chu, null)).startsWith("401");
        assertThat(goiApi(get("/api/v1/ung-dung/toi"), null, null)).startsWith("401");
        assertThat(goiApi(get("/api/v1/ung-dung/toi"), "rac", null)).startsWith("401");
        assertThat(goiApi(post("/api/v1/ung-dung/dang-nhap-thu"), null,
                "{\"soDienThoai\":\"0901234567\",\"ma\":\"sai\",\"vaiTro\":\"hoi-vien\"}")).startsWith("401");
        assertThat(goiApi(post("/api/v1/ung-dung/dang-nhap-thu"), null,
                "{\"soDienThoai\":\"0999999999\",\"ma\":\"" + MA + "\",\"vaiTro\":\"hoi-vien\"}")).startsWith("403");
    }

    @Test
    @DisplayName("HLV đặt hộ gói mình phụ trách rồi huỷ; báo bận thì hội viên không đặt được")
    void hlvDatHoVaBaoBan() throws Exception {
        long[] g = goi("PT 10 buổi", "active", "now() + interval '30 day'", 10);
        LocalDate mai = LocalDate.now(VN).plusDays(1);
        xepCa(mai);
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            quyen(st, CustomerScopeFixtures.ROLE_COACH, "'BOOKING_CREATE','BOOKING_CANCEL'");
        }
        String pt = dangNhap("0911111111", "hlv");
        String hv = dangNhap("0901234567", "hoi-vien");

        // Chưa được giao phụ trách: không thấy, không đặt được.
        assertThat(goiApi(get("/api/v1/ung-dung/hlv/goi"), pt, null)).isEqualTo("200 []");
        assertThat(goiApi(post("/api/v1/ung-dung/hlv/pt"), pt, datLich(g, mai, "09:00"))).startsWith("404");

        giaoPhuTrach(g[1]);
        assertThat(goiApi(get("/api/v1/ung-dung/hlv/goi"), pt, null))
                .startsWith("200").contains("khachTen").doesNotContain("901 234");
        assertThat(goiApi(get("/api/v1/ung-dung/hlv/khung-trong?goiId=" + g[3] + "&ngay=" + mai), pt, null))
                .startsWith("200").contains("batDau");
        String dat = goiApi(post("/api/v1/ung-dung/hlv/pt"), pt, datLich(g, mai, "09:00"));
        assertThat(dat).startsWith("200").contains("\"huy\"");
        String id = lay(dat, "id");
        // Hội viên không dùng được đường của HLV.
        assertThat(goiApi(post("/api/v1/ung-dung/hlv/pt/" + id + "/huy"), hv, "{}")).startsWith("403");
        assertThat(goiApi(get("/api/v1/ung-dung/hlv/goi"), hv, null)).startsWith("403");
        assertThat(goiApi(post("/api/v1/ung-dung/hlv/pt/" + id + "/huy"), pt, "{}"))
                .startsWith("200").contains("\"cancelled\"");

        String ban = "{\"locationId\":\"" + b1 + "\",\"ngay\":\"" + mai
                + "\",\"batDau\":\"14:00\",\"ketThuc\":\"15:00\",\"lyDo\":\"Việc riêng\"}";
        assertThat(goiApi(post("/api/v1/ung-dung/hlv/ban"), pt, ban)).startsWith("200");
        assertThat(goiApi(post("/api/v1/ung-dung/hlv/ban"), pt, ban)).startsWith("409");
        assertThat(goiApi(post("/api/v1/ung-dung/pt"), hv, datLich(g, mai, "14:00"))).startsWith("409");
        String ds = goiApi(get("/api/v1/ung-dung/hlv/ban"), pt, null);
        assertThat(ds).startsWith("200").contains("Việc riêng").contains("\"tuHuyDuoc\":true");
        String banId = String.valueOf(so("SELECT max(id) FROM employee_busy_blocks WHERE tenant_id = " + T));
        assertThat(goiApi(post("/api/v1/ung-dung/hlv/ban/" + banId + "/huy"), hv, null)).startsWith("403");
        assertThat(goiApi(post("/api/v1/ung-dung/hlv/ban/" + banId + "/huy"), pt, null)).startsWith("200");
        assertThat(goiApi(post("/api/v1/ung-dung/pt"), hv, datLich(g, mai, "14:00"))).startsWith("200");
    }

    @Test
    @DisplayName("Công tắc huỷ muộn: bật thì hội viên huỷ bị trừ, HLV huỷ không trừ; tắt thì không trừ")
    void congTacHuyMuon() throws Exception {
        long[] g = goi("PT 10 buổi", "active", "now() + interval '30 day'", 10);
        LocalDate mai = LocalDate.now(VN).plusDays(1);
        xepCa(mai);
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            quyen(st, CustomerScopeFixtures.ROLE_COACH, "'BOOKING_CREATE','BOOKING_CANCEL'");
        }
        // Hạn huỷ 7 ngày: buổi ngày mai huỷ lúc nào cũng là huỷ muộn.
        datCauHinh(true, 10080);
        String hv = dangNhap("0901234567", "hoi-vien");
        String pt = dangNhap("0911111111", "hlv");

        String a = datVaXacNhan(g, mai, "09:00", hv, pt);
        assertThat(goiApi(post("/api/v1/ung-dung/hlv/pt/" + a + "/huy"), pt, "{}"))
                .startsWith("200").contains("\"daTruBuoi\":false");
        String b = datVaXacNhan(g, mai, "10:00", hv, pt);
        assertThat(goiApi(post("/api/v1/ung-dung/pt/" + b + "/huy"), hv, "{}"))
                .startsWith("200").contains("\"daTruBuoi\":true");

        datCauHinh(false, 10080);
        String c = datVaXacNhan(g, mai, "11:00", hv, pt);
        assertThat(goiApi(post("/api/v1/ung-dung/pt/" + c + "/huy"), hv, "{}"))
                .startsWith("200").contains("\"daTruBuoi\":false");
    }

    private void datCauHinh(boolean tru, int hanPhut) {
        var p = world.principal(T, CustomerScopeFixtures.ROLE_ADMIN, b1);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
        try {
            var sau = lichPt.datCauHinh(new LichPtViews.DatCauHinh(null, true, 30, 15, null, tru, hanPhut,
                    null, null, null, null, null));
            assertThat(sau.huyMuonTruBuoi()).isEqualTo(tru);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private String datVaXacNhan(long[] g, LocalDate ngay, String gio, String hv, String pt) throws Exception {
        String id = lay(goiApi(post("/api/v1/ung-dung/pt"), hv, datLich(g, ngay, gio)), "id");
        assertThat(goiApi(post("/api/v1/ung-dung/hlv/pt/" + id + "/xac-nhan"), pt, null)).startsWith("200");
        return id;
    }

    @Test
    @DisplayName("Lớp nhóm: hội viên đăng ký / huỷ từng buổi theo hạn của lớp; HLV thêm, bỏ học viên buổi mình dạy")
    void lopNhomTungBuoi() throws Exception {
        long[] g = goi("Gym + Class", "active", "now() + interval '30 day'", 10);
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            st.executeUpdate("INSERT INTO membership_entitlements (tenant_id, membership_id, participant_id,"
                    + " service_type_id, usage_kind, is_unlimited) VALUES (" + T + ", " + g[1]
                    + ", " + g[2] + ", " + dichVu + ", 'class', true)");
            quyen(st, CustomerScopeFixtures.ROLE_STAFF, "'CLASS_BOOK'");
            quyen(st, CustomerScopeFixtures.ROLE_COACH, "'CLASS_BOOK'");
        }
        // Lớp học mỗi ngày từ ngày mai; hạn tự huỷ 7 ngày để buổi gần đã quá hạn, buổi xa còn hạn.
        LocalDate mai = LocalDate.now(VN).plusDays(1);
        String lopId;
        var p = world.principal(T, CustomerScopeFixtures.ROLE_ADMIN, b1);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
        try {
            var dm = lopNhom.luuDanhMuc(null, new LopNhomViews.LuuDanhMuc("Yoga 996", null));
            var studio = lopNhom.taoStudio(new LopNhomViews.LuuStudio(String.valueOf(b1), "S996", "Studio 996", 20));
            lopId = lopNhom.taoLop(new LopNhomViews.LuuLop("Yoga 996", dm.id(), String.valueOf(b1), String.valueOf(hlv),
                    studio.id(), 5, mai.toString(), mai.plusDays(12).toString(), "07:00", 60,
                    List.of(1, 2, 3, 4, 5, 6, 7), null, 10080)).id();
        } finally {
            SecurityContextHolder.clearContext();
        }
        String gan = String.valueOf(so("SELECT id FROM sessions WHERE tenant_id = " + T + " AND series_id = " + lopId
                + " ORDER BY starts_at LIMIT 1"));
        String xa = String.valueOf(so("SELECT id FROM sessions WHERE tenant_id = " + T + " AND series_id = " + lopId
                + " ORDER BY starts_at OFFSET 10 LIMIT 1"));
        String hv = dangNhap("0901234567", "hoi-vien");
        String pt = dangNhap("0911111111", "hlv");

        assertThat(goiApi(get("/api/v1/ung-dung/lop"), hv, null)).startsWith("200").contains("Yoga 996").contains("dang-ky");
        assertThat(goiApi(post("/api/v1/ung-dung/lop/" + gan + "/dang-ky"), hv, null)).startsWith("200");
        assertThat(goiApi(post("/api/v1/ung-dung/lop/" + gan + "/dang-ky"), hv, null)).startsWith("409");
        assertThat(goiApi(post("/api/v1/ung-dung/lop/" + gan + "/huy"), hv, null)).startsWith("409").contains("quá hạn");
        assertThat(goiApi(post("/api/v1/ung-dung/lop/" + xa + "/dang-ky"), hv, null)).startsWith("200");
        assertThat(goiApi(post("/api/v1/ung-dung/lop/" + xa + "/huy"), hv, null)).startsWith("200");

        // Hội viên không dùng được đường của HLV; người khác không huỷ được đăng ký này.
        assertThat(goiApi(get("/api/v1/ung-dung/hlv/lop/" + gan), hv, null)).startsWith("403");
        assertThat(goiApi(post("/api/v1/ung-dung/lop/" + gan + "/huy"), dangNhap("0907654321", "hoi-vien"), null))
                .startsWith("404");

        assertThat(goiApi(get("/api/v1/ung-dung/hlv/lop"), pt, null)).startsWith("200").contains("Yoga 996");
        String ds = goiApi(get("/api/v1/ung-dung/hlv/lop/" + gan), pt, null);
        assertThat(ds).startsWith("200").contains("khachTen").doesNotContain("901 234");
        String dk = lay(ds, "dangKyId");
        assertThat(goiApi(post("/api/v1/ung-dung/hlv/lop/" + xa + "/bo/" + dk), pt, null)).startsWith("404");
        assertThat(goiApi(post("/api/v1/ung-dung/hlv/lop/" + gan + "/bo/" + dk), pt, null)).startsWith("200");
        assertThat(goiApi(post("/api/v1/ung-dung/hlv/lop/" + gan + "/them"), pt,
                "{\"khachId\":\"" + khach + "\"}")).startsWith("200");
        assertThat(goiApi(get("/api/v1/ung-dung/hlv/lop/" + gan + "/hoi-vien?q=a"), pt, null)).isEqualTo("200 []");
    }

    // ═══════════════════════════════ Gọi API ═══════════════════════════════

    private String goiApi(MockHttpServletRequestBuilder req, String token, String body) throws Exception {
        if (token != null) req.header("Authorization", "Bearer " + token);
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        var res = mvc.perform(req).andReturn().getResponse();
        SecurityContextHolder.clearContext();
        return res.getStatus() + " " + res.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    }

    private String dangNhap(String so, String vaiTro) throws Exception {
        String res = goiApi(post("/api/v1/ung-dung/dang-nhap-thu"), null,
                "{\"soDienThoai\":\"" + so + "\",\"ma\":\"" + MA + "\",\"vaiTro\":\"" + vaiTro + "\"}");
        assertThat(res).startsWith("200");
        return lay(res, "token");
    }

    private static String lay(String json, String truong) {
        var m = Pattern.compile("\"" + truong + "\":\"([^\"]+)\"").matcher(json);
        assertThat(m.find()).as(json).isTrue();
        return m.group(1);
    }

    private String datLich(long[] g, LocalDate ngay, String gio) {
        return "{\"goiId\":\"" + g[3] + "\",\"hlvId\":\"" + hlv + "\",\"batDau\":\"" + ngay + "T" + gio
                + ":00+07:00\",\"thoiLuongPhut\":60}";
    }

    // ═══════════════════════════════ Dựng dữ liệu ═══════════════════════════════

    private void xepCa(LocalDate ngay) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            st.executeUpdate("INSERT INTO employee_shifts (tenant_id, employee_id, branch_id, starts_at, ends_at,"
                    + " assigned_by) VALUES (" + T + ", " + hlv + ", " + b1 + ", '" + ngay + " 06:00+07', '" + ngay
                    + " 21:00+07', " + admin + ")");
        }
    }

    private void giaoPhuTrach(long membershipId) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            st.executeUpdate("INSERT INTO membership_staff_assignments (tenant_id, membership_id, employee_id,"
                    + " assignment_role, valid_from) VALUES (" + T + ", " + membershipId + ", " + hlv
                    + ", 'trainer', now() - interval '1 day')");
        }
    }

    private void quyen(Statement st, int vaiTro, String ma) throws SQLException {
        st.executeUpdate("INSERT INTO app_role_permissions (tenant_id, role_id, permission_id) SELECT " + T + ", "
                + world.roleId(T, vaiTro) + ", p.id FROM permissions p WHERE p.code IN (" + ma + ")"
                + " ON CONFLICT (tenant_id, role_id, permission_id) DO NOTHING");
    }

    /** @return {orderId, membershipId, participantId, entitlementId} */
    private long[] goi(String ten, String trangThai, String hetHan, int soBuoi) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            String so = "IT996-" + (++soDon);
            long don = mot(st, "INSERT INTO orders (tenant_id, order_no, branch_id, customer_id, channel, status, currency,"
                    + " created_by) VALUES (" + T + ", '" + so + "', " + b1 + ", " + khach
                    + ", 'contract', 'confirmed', 'VND', " + admin + ") RETURNING id");
            long dong = mot(st, "INSERT INTO order_items (tenant_id, order_id, line_no, product_version_id,"
                    + " description_snapshot, quantity, unit_price_gross, discount_rate, discount_amount, tax_rate,"
                    + " gross_amount, tax_amount, net_amount) VALUES (" + T + ", " + don + ", 1, " + pv
                    + ", '" + ten + "', 1, 1000000, 0, 0, 0, 1000000, 0, 1000000) RETURNING id");
            long goi = mot(st, "INSERT INTO memberships (tenant_id, membership_no, order_item_id, status, activated_at,"
                    + " valid_from, valid_until, max_participants_snapshot, activation_payment_ratio_snapshot,"
                    + " cancel_cutoff_minutes_snapshot, deduct_late_cancel_snapshot, deduct_no_show_snapshot) VALUES ("
                    + T + ", '" + so + "', " + dong + ", '" + trangThai + "', now() - interval '10 day',"
                    + " now() - interval '10 day', " + hetHan + ", 1, 1, 0, false, false) RETURNING id");
            long ghe = mot(st, "INSERT INTO membership_participants (tenant_id, membership_id, customer_id, is_bearer,"
                    + " valid_from, created_at, updated_at) VALUES (" + T + ", " + goi + ", " + khach
                    + ", false, now() - interval '10 day', now(), now()) RETURNING id");
            long quyen = mot(st, "INSERT INTO membership_entitlements (tenant_id, membership_id, participant_id,"
                    + " service_type_id, usage_kind, is_unlimited, initial_units_snapshot) VALUES (" + T + ", "
                    + goi + ", " + ghe + ", " + dichVu + ", 'pt', false, " + soBuoi + ") RETURNING id");
            st.executeUpdate("INSERT INTO usage_ledger (tenant_id, entitlement_id, entry_type, delta_units,"
                    + " created_by, idempotency_key) VALUES (" + T + ", " + quyen + ", 'grant', " + soBuoi
                    + ", " + admin + ", 'grant-" + quyen + "')");
            return new long[]{don, goi, ghe, quyen};
        }
    }

    private long so(String s) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            try (ResultSet rs = st.executeQuery(s)) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private void don() throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            for (String s : List.of(
                    "DELETE FROM class_registrations WHERE tenant_id = " + T,
                    "DELETE FROM pt_session_reviews WHERE tenant_id = " + T,
                    "DELETE FROM booking_events WHERE tenant_id = " + T,
                    "DELETE FROM employee_busy_blocks WHERE tenant_id = " + T,
                    "DELETE FROM pt_booking_policies WHERE tenant_id = " + T,
                    "DELETE FROM employee_shifts WHERE tenant_id = " + T,
                    "DELETE FROM usage_ledger WHERE tenant_id = " + T,
                    "DELETE FROM bookings WHERE tenant_id = " + T,
                    "DELETE FROM session_staff WHERE tenant_id = " + T,
                    "DELETE FROM sessions WHERE tenant_id = " + T,
                    "DELETE FROM membership_entitlements WHERE tenant_id = " + T,
                    "DELETE FROM class_series WHERE tenant_id = " + T,
                    "DELETE FROM class_categories WHERE tenant_id = " + T,
                    "DELETE FROM spaces WHERE tenant_id = " + T + " AND code = 'S996'",
                    "DELETE FROM service_types WHERE tenant_id = " + T)) {
                try {
                    st.executeUpdate(s);
                } catch (SQLException ignored) {
                    // Bảng không có ở schema này.
                }
            }
        }
        world.removeWorld(T);
    }

    private void nguCanh(Statement st) throws SQLException {
        st.execute("SELECT set_config('crm.tenant_id', '" + T + "', false)");
        st.execute("SELECT set_config('crm.user_id', '" + admin + "', false)");
    }

    private static long mot(Statement st, String s) throws SQLException {
        try (ResultSet rs = st.executeQuery(s)) {
            rs.next();
            return rs.getLong(1);
        }
    }
}
