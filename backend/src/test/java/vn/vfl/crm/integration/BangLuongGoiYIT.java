package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.nhanvien.NhanSuViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.hr.BangLuongService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * S-01B (kế hoạch 4 tuần, SRS Nhân sự Đợt 0) — hai lỗi của bảng lương gợi ý:
 * <ul>
 *   <li>L1: buổi lớp nhóm ghi {@code session_kind = 'group_class'} nhưng bảng lương chỉ lọc
 *       {@code class/lop/group/sgt}, nên HLV lớp nhóm luôn 0 buổi.</li>
 *   <li>L5: doanh số tính hoa hồng phải bỏ VAT và phí POS, và không trừ hoàn tiền cho khách.</li>
 * </ul>
 */
@RequiresTestDatabase
@DisplayName("Bảng lương gợi ý: buổi lớp nhóm và doanh số (S-01B)")
class BangLuongGoiYIT {

    private static final long TENANT = 942L;
    private static final String THANG = "2026-10";

    @Autowired private TenantFixtures tenants;
    @Autowired private BangLuongService bangLuong;

    private CustomerScopeFixtures world;
    private long b1;
    private long giamDoc;
    private long hlv;
    private long sale;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        don();
        world.seedWorld(TENANT, "t942");
        b1 = world.branch1(TENANT);
        giamDoc = world.userId(TENANT, CustomerScopeFixtures.ROLE_DIRECTOR);
        hlv = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_COACH);
        sale = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_STAFF);
        long khach = world.customerAtB1(TENANT);
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            // Buổi lớp nhóm 60 phút, HLV dạy, có một người tham dự; đơn giá lớp 200.000 đ.
            st.executeUpdate("INSERT INTO staff_pro_skills (tenant_id, employee_id, coach_types, rate_class)"
                    + " VALUES (" + TENANT + ", " + hlv + ", '[\"group_fitness\"]', 200000)");
            long dv = mot(st, "INSERT INTO service_types (tenant_id, code, name) VALUES (" + TENANT
                    + ", 'GX', 'Lớp nhóm') RETURNING id");
            long buoi = mot(st, "INSERT INTO sessions (tenant_id, branch_id, service_type_id, session_kind, name,"
                    + " starts_at, ends_at, capacity, status, created_by) VALUES (" + TENANT + ", " + b1 + ", " + dv
                    + ", 'group_class', 'Yoga', TIMESTAMPTZ '2026-10-15 18:00+07', TIMESTAMPTZ '2026-10-15 19:00+07',"
                    + " 20, 'completed', " + giamDoc + ") RETURNING id");
            st.executeUpdate("INSERT INTO session_staff (tenant_id, session_id, employee_id) VALUES (" + TENANT + ", "
                    + buoi + ", " + hlv + ")");
            st.executeUpdate("INSERT INTO bookings (tenant_id, session_id, customer_id, is_trial, status, created_by)"
                    + " VALUES (" + TENANT + ", " + buoi + ", " + khach + ", true, 'completed', " + giamDoc + ")");

            // Hợp đồng 10.800.000 đ (đã gồm VAT 8%), Sale được ghi nhận 100%.
            long sp = mot(st, "INSERT INTO products (tenant_id, code, name, product_type, revenue_category)"
                    + " VALUES (" + TENANT + ", 'MBS-942', 'MBS', 'membership', 'MBS') RETURNING id");
            long pv = mot(st, "INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from,"
                    + " list_price_gross, tax_rate, duration_months, duration_days) VALUES (" + TENANT + ", " + sp
                    + ", 1, TIMESTAMPTZ '2026-01-01 00:00+07', 10800000, 0.08, 12, 0) RETURNING id");
            long don = mot(st, "INSERT INTO orders (tenant_id, order_no, branch_id, customer_id, channel, status,"
                    + " currency, created_by) VALUES (" + TENANT + ", 'ORD-942', " + b1 + ", " + khach
                    + ", 'contract', 'confirmed', 'VND', " + giamDoc + ") RETURNING id");
            long dong = mot(st, "INSERT INTO order_items (tenant_id, order_id, line_no, product_version_id, sale_type,"
                    + " description_snapshot, quantity, unit_price_gross, discount_rate, discount_amount, tax_rate,"
                    + " gross_amount, tax_amount, net_amount, is_gift, bonus_months, bonus_days, bonus_sessions)"
                    + " VALUES (" + TENANT + ", " + don + ", 1, " + pv + ", 'new', 'MBS 12 tháng', 1, 10000000, 0, 0,"
                    + " 0.08, 10800000, 800000, 10000000, false, 0, 0, 0) RETURNING id");
            st.executeUpdate("INSERT INTO sales_attributions (tenant_id, order_item_id, employee_id, credit_group,"
                    + " share_ratio) VALUES (" + TENANT + ", " + dong + ", " + sale + ", 'SALE', 1)");

            // Phiếu thu đủ tiền qua POS, phí 108.000 đ; sau đó hoàn 1.080.000 đ cho khách.
            long thu = phieu(st, don, "receipt", null, 10800000, 108000, "2026-10-10 10:00+07");
            st.executeUpdate(phanBo(thu, dong, 10800000, 800000, 108000));
            long hoan = phieu(st, don, "refund", thu, 1080000, 0, "2026-10-20 10:00+07");
            st.executeUpdate(phanBo(hoan, dong, 1080000, 80000, 0));
        }
        lamNguoi(giamDoc(Set.of("HR_VIEW", "PAYROLL_VIEW")));
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        don();
    }

    @Test
    @DisplayName("L1: buổi group_class được tính cho HLV dạy, theo đơn giá lớp")
    void buoiLopNhomDuocTinh() {
        NhanSuViews.BangLuongLop bang = bangLuong.luongLop(THANG, String.valueOf(b1));

        assertThat(bang.buoi()).hasSize(1);
        NhanSuViews.DongHlv dong = bang.hlv().stream()
                .filter(d -> d.nhanVien().id().equals(String.valueOf(hlv))).findFirst().orElseThrow();
        assertThat(dong.buoiLop()).isEqualTo(1);
        assertThat(dong.thanhTien()).isEqualTo(200_000L);
    }

    @Test
    @DisplayName("L5: doanh số = (thu − phí POS) ÷ 1,08; hoàn tiền không trừ")
    void doanhSoBoVatPhiPosKhongTruHoan() {
        NhanSuViews.BangHoaHong bang = bangLuong.hoaHong(THANG, String.valueOf(b1));

        NhanSuViews.DongHoaHong dong = bang.dong().stream()
                .filter(d -> d.nhanVien().id().equals(String.valueOf(sale))).findFirst().orElseThrow();
        // (10.800.000 − 108.000) ÷ 1,08 = 9.900.000. Cách cũ (thu − hoàn, không bỏ VAT / phí) ra 9.720.000.
        assertThat(dong.doanhSoXacMinh()).isEqualTo(9_900_000L);
    }

    @Test
    @DisplayName("S-03: thiếu PAYROLL_VIEW thì không xem được bảng lương, dù là Giám đốc")
    void thieuPayrollViewThiBi403() {
        lamNguoi(giamDoc(Set.of("HR_VIEW")));

        assertThatThrownBy(() -> bangLuong.hoaHong(THANG, String.valueOf(b1)))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getStatus()).isEqualTo(403));
    }

    @Test
    @DisplayName("S-03: thiếu HR_VIEW thì không vào được Nhân sự — không còn qua cổng bằng tên vai trò")
    void thieuHrViewThiBiChan() {
        lamNguoi(giamDoc(Set.of("PAYROLL_VIEW")));

        assertThatThrownBy(() -> bangLuong.luongLop(THANG, String.valueOf(b1)))
                .isInstanceOf(AccessDeniedException.class);
    }

    // ─────────────────────────────────────────────────────────────────

    private TenantUserPrincipal giamDoc(Set<String> quyen) {
        return world.principalWithAuthorities(TENANT, CustomerScopeFixtures.ROLE_DIRECTOR, quyen);
    }


    private long phieu(Statement st, long don, String chieu, Long goc, long tien, long phiPos, String luc)
            throws SQLException {
        String ma = "PT-942-" + chieu + "-" + System.nanoTime();
        return mot(st, "INSERT INTO payments (tenant_id, receipt_no, order_id, direction, original_payment_id, method,"
                + " amount, pos_fee, notes, status, paid_at, received_by, idempotency_key, confirmed_at, confirmed_by) VALUES ("
                + TENANT + ", '" + ma + "', " + don + ", '" + chieu + "', " + (goc == null ? "NULL" : goc)
                // crm_guard_refund (V28): phiếu hoàn phải có lý do.
                + ", 'card', " + tien + ", " + phiPos + ", " + (goc == null ? "NULL" : "'Khách đổi ý'")
                + ", 'confirmed', TIMESTAMPTZ '" + luc + "', " + giamDoc
                + ", '" + ma + "', TIMESTAMPTZ '" + luc + "', " + giamDoc + ") RETURNING id");
    }

    private String phanBo(long phieu, long dong, long gross, long thue, long phiPos) {
        return "INSERT INTO payment_allocations (tenant_id, payment_id, order_item_id, gross_amount, tax_amount,"
                + " net_amount, allocated_pos_fee) VALUES (" + TENANT + ", " + phieu + ", " + dong + ", " + gross
                + ", " + thue + ", " + (gross - thue) + ", " + phiPos + ")";
    }

    private void don() throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("DELETE FROM staff_pro_skills WHERE tenant_id = " + TENANT);
        }
        world.removeWorld(TENANT);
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
