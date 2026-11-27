package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.hoivien.HoiVienResponse;
import vn.vfl.crm.dto.hoivien.TakeCareViews.GhiTakeCare;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.hoivien.HoiVienService;
import vn.vfl.crm.service.hoivien.HoiVienTakeCareService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 27/11/2026 — màn Hội viên: gói còn hạn, ngày hết hạn xa nhất, thứ tự ưu tiên, sale / PT phụ trách và lịch sử
 * take care (V63).
 */
@RequiresTestDatabase
@DisplayName("Hội viên: gói còn hạn + take care (27/11)")
class HoiVienTakeCareIT {

    private static final long TENANT = 993L;
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired private TenantFixtures tenants;
    @Autowired private HoiVienService hoiVien;
    @Autowired private HoiVienTakeCareService takeCare;

    private CustomerScopeFixtures world;
    private long b1;
    private long sp;
    private long pv;
    private int soDon;
    /** Hội viên theo kịch bản. */
    private long hvHaiGoi, hvConHan100, hvHetHan5, hvHetHan50, hvChuaCoGoi;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        world.removeWorld(TENANT);
        world.seedWorld(TENANT, "t993");
        world.grantMembershipPermissions(TENANT); // LEADER: MEMBER_VIEW + MEMBER_MANAGE
        b1 = world.branch1(TENANT);
        long admin = world.userId(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.execute("SELECT set_config('crm.tenant_id', '" + TENANT + "', false)");
            st.execute("SELECT set_config('crm.user_id', '" + admin + "', false)");
            // Sale (STAFF) và PT (COACH) chỉ xem được hội viên, không quản lý.
            for (int vaiTro : new int[]{CustomerScopeFixtures.ROLE_STAFF, CustomerScopeFixtures.ROLE_COACH}) {
                st.executeUpdate("INSERT INTO app_role_permissions (tenant_id, role_id, permission_id)"
                        + " SELECT " + TENANT + ", " + world.roleId(TENANT, vaiTro) + ", p.id FROM permissions p"
                        + " WHERE p.code = 'MEMBER_VIEW' ON CONFLICT DO NOTHING");
            }
            sp = mot(st, "INSERT INTO products (tenant_id, code, name, product_type, revenue_category)"
                    + " VALUES (" + TENANT + ", 'MBS-993', 'MBS', 'membership', 'MBS') RETURNING id");
            pv = mot(st, "INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from,"
                    + " list_price_gross, tax_rate, duration_months, duration_days) VALUES (" + TENANT + ", " + sp
                    + ", 1, now() - interval '400 day', 1000000, 0, 12, 0) RETURNING id");

            hvHaiGoi = hoiVien(st, 41, "MEM-993-A");
            long goiDai = goi(st, 41, "MBS 12 tháng", "active", 300);
            long goiBaoLuu = goi(st, 41, "PT 10 buổi", "frozen", 20);
            giao(st, goiDai, "care_sale", world.employeeId(TENANT, CustomerScopeFixtures.ROLE_STAFF));
            giao(st, goiBaoLuu, "trainer", world.employeeId(TENANT, CustomerScopeFixtures.ROLE_COACH));

            hvConHan100 = hoiVien(st, 42, "MEM-993-B");
            goi(st, 42, "MBS 6 tháng", "active", 100);
            hvHetHan5 = hoiVien(st, 43, "MEM-993-C");
            goi(st, 43, "MBS 1 tháng", "expired", -5);
            hvHetHan50 = hoiVien(st, 44, "MEM-993-D");
            goi(st, 44, "MBS 3 tháng", "expired", -50);
            hvChuaCoGoi = hoiVien(st, 45, "MEM-993-E");
        }
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        world.removeWorld(TENANT);
    }

    @Test
    @DisplayName("Danh sách: còn hạn (hạn gần → xa), rồi hết hạn gần đây, chưa có gói cuối; đủ cột gói và phụ trách")
    void danhSach() {
        lamNguoi(world.principal(TENANT, CustomerScopeFixtures.ROLE_LEADER, b1));

        var trang = hoiVien.list(null, null, null, 1, 20);
        assertThat(trang.getItems()).extracting(HoiVienResponse::getId).containsExactly(
                id(hvConHan100), id(hvHaiGoi), id(hvHetHan5), id(hvHetHan50), id(hvChuaCoGoi));
        assertThat(trang.getTotal()).isEqualTo(5);

        HoiVienResponse a = trang.getItems().get(1);
        assertThat(a.getGoiConHan()).extracting(HoiVienResponse.GoiConHan::ten)
                .containsExactly("PT 10 buổi", "MBS 12 tháng");
        assertThat(a.getNgayHetHan()).isEqualTo(LocalDate.now(VN).plusDays(300).toString());
        assertThat(a.getSaleTakeCareTen()).isEqualTo("STAFF " + TENANT);
        assertThat(a.getPtTakeCareTen()).isEqualTo("COACH " + TENANT);

        HoiVienResponse hetHan = trang.getItems().get(2);
        assertThat(hetHan.getGoiConHan()).isEmpty();
        assertThat(hetHan.getNgayHetHan()).isNull();

        // Phân trang trong SQL: trang 2 cỡ 2 là đúng hai dòng giữa.
        var trang2 = hoiVien.list(null, null, null, 2, 2);
        assertThat(trang2.getItems()).extracting(HoiVienResponse::getId)
                .containsExactly(id(hvHetHan5), id(hvHetHan50));
        assertThat(trang2.getTotal()).isEqualTo(5);
    }

    @Test
    @DisplayName("Take care: sale / PT phụ trách ghi đúng vai trò, quản lý ghi cả hai, người khác bị chặn")
    void ghiTakeCare() {
        var sale = world.principal(TENANT, CustomerScopeFixtures.ROLE_STAFF, b1);
        lamNguoi(sale);
        assertThat(hoiVien.getById(hvHaiGoi).getTakeCareDuocGhi()).containsExactly("sale");
        var lan1 = takeCare.ghi(hvHaiGoi, new GhiTakeCare("sale",
                OffsetDateTime.now(VN).minusDays(2), "Gọi nhắc lịch tập"));
        assertThat(lan1.nhanVienTen()).isEqualTo("STAFF " + TENANT);
        assertThatThrownBy(() -> takeCare.ghi(hvHaiGoi, new GhiTakeCare("pt", null, "x")))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getStatus()).isEqualTo(403));
        // Không phụ trách hội viên này.
        assertThatThrownBy(() -> takeCare.ghi(hvConHan100, new GhiTakeCare("sale", null, "x")))
                .isInstanceOf(ProblemException.class);
        assertThatThrownBy(() -> takeCare.ghi(hvHaiGoi,
                new GhiTakeCare("sale", OffsetDateTime.now(VN).plusDays(1), "x")))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getErrors()).containsKey("thoiDiem"));

        lamNguoi(world.principal(TENANT, CustomerScopeFixtures.ROLE_COACH, b1));
        takeCare.ghi(hvHaiGoi, new GhiTakeCare("pt", null, "Đo InBody"));

        lamNguoi(world.principal(TENANT, CustomerScopeFixtures.ROLE_LEADER, b1));
        assertThat(hoiVien.getById(hvConHan100).getTakeCareDuocGhi()).containsExactly("sale", "pt");
        takeCare.ghi(hvConHan100, new GhiTakeCare("pt", null, "Quản lý ghi hộ"));
        takeCare.ghi(hvHaiGoi, new GhiTakeCare("sale", OffsetDateTime.now(VN).minusDays(1), "Mời gia hạn"));

        HoiVienResponse a = hoiVien.list(null, null, null, 1, 20).getItems().stream()
                .filter(h -> h.getId().equals(id(hvHaiGoi))).findFirst().orElseThrow();
        assertThat(a.getSaleTakeCareGhiChu()).isEqualTo("Mời gia hạn");
        assertThat(a.getPtTakeCareGhiChu()).isEqualTo("Đo InBody");
        assertThat(a.getPtTakeCareLuc()).isNotNull();

        var lichSu = takeCare.lichSu(hvHaiGoi, null, 1, 2);
        assertThat(lichSu.total()).isEqualTo(3);
        assertThat(lichSu.totalPages()).isEqualTo(2);
        assertThat(lichSu.items()).extracting(t -> t.ghiChu()).containsExactly("Đo InBody", "Mời gia hạn");
        assertThat(takeCare.lichSu(hvHaiGoi, "sale", 1, 20).items()).hasSize(2);
        assertThatThrownBy(() -> takeCare.lichSu(hvHaiGoi, "le-tan", 1, 20)).isInstanceOf(ProblemException.class);
    }

    // ── dữ liệu ──────────────────────────────────────────────────────

    private long hoiVien(Statement st, int hauTo, String ma) throws SQLException {
        long khach = TENANT * 100 + hauTo;
        st.executeUpdate("INSERT INTO customers (id, tenant_id, customer_code, full_name, phone) VALUES ("
                + khach + ", " + TENANT + ", 'CUS-" + khach + "', 'Khách " + hauTo + "', '0900" + khach + "')");
        return mot(st, "INSERT INTO members (tenant_id, customer_id, member_code, home_branch_id, joined_at)"
                + " VALUES (" + TENANT + ", " + khach + ", '" + ma + "', " + b1 + ", now() - interval '30 day')"
                + " RETURNING id");
    }

    /** Gói của khách {@code hauTo}, hết hạn sau {@code conNgay} ngày (âm = đã qua). */
    private long goi(Statement st, int hauTo, String ten, String trangThai, int conNgay) throws SQLException {
        long khach = TENANT * 100 + hauTo;
        String so = "IT993-" + (++soDon);
        long don = mot(st, "INSERT INTO orders (tenant_id, order_no, branch_id, customer_id, channel, status, currency,"
                + " created_by) VALUES (" + TENANT + ", '" + so + "', " + b1 + ", " + khach
                + ", 'contract', 'confirmed', 'VND', " + world.userId(TENANT, CustomerScopeFixtures.ROLE_ADMIN)
                + ") RETURNING id");
        long dong = mot(st, "INSERT INTO order_items (tenant_id, order_id, line_no, product_version_id,"
                + " description_snapshot, quantity, unit_price_gross, discount_rate, discount_amount, tax_rate,"
                + " gross_amount, tax_amount, net_amount) VALUES (" + TENANT + ", " + don + ", 1, " + pv
                + ", '" + ten + "', 1, 1000000, 0, 0, 0, 1000000, 0, 1000000) RETURNING id");
        long goi = mot(st, "INSERT INTO memberships (tenant_id, membership_no, order_item_id, status, activated_at,"
                + " valid_from, valid_until, max_participants_snapshot, activation_payment_ratio_snapshot,"
                + " cancel_cutoff_minutes_snapshot, deduct_late_cancel_snapshot, deduct_no_show_snapshot) VALUES ("
                + TENANT + ", '" + so + "', " + dong + ", '" + trangThai + "', now() - interval '400 day',"
                + " now() - interval '400 day', now() + interval '" + conNgay + " day', 1, 1, 0, false, false)"
                + " RETURNING id");
        st.executeUpdate("INSERT INTO membership_participants (tenant_id, membership_id, customer_id, is_bearer,"
                + " valid_from, created_at, updated_at) VALUES (" + TENANT + ", " + goi + ", " + khach
                + ", false, now() - interval '400 day', now(), now())");
        return goi;
    }

    private void giao(Statement st, long goi, String vaiTro, long nhanVien) throws SQLException {
        st.executeUpdate("INSERT INTO membership_staff_assignments (tenant_id, membership_id, employee_id,"
                + " assignment_role, valid_from) VALUES (" + TENANT + ", " + goi + ", " + nhanVien + ", '"
                + vaiTro + "', now() - interval '10 day')");
    }

    private static String id(long v) {
        return String.valueOf(v);
    }

    private void lamNguoi(TenantUserPrincipal p) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }

    private static long mot(Statement st, String s) throws SQLException {
        try (ResultSet rs = st.executeQuery(s)) {
            rs.next();
            return rs.getLong(1);
        }
    }
}
