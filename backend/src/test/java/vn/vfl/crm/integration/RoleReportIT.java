package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.common.Paged;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.report.RoleReportService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Role overview reports (bug log rows 42/43) on the real schema.
 *
 * <p>Today at B1 (8% VAT):
 * <ul>
 *   <li>A — new membership, sellers STAFF + COACH: deposit 540k + balance 540k (POS fee 10k) →
 *       500k + 490k without VAT.</li>
 *   <li>B — PT renewal, seller COACH: receipt 2 160k with no allocation, refund 216k → 1 800k.</li>
 *   <li>C — retail, no seller: 108k → 100k.</li>
 *   <li>D — new membership sold yesterday (first receipt yesterday), seller STAFF: 1 080k today → 1 000k.</li>
 * </ul>
 */
@RequiresTestDatabase
@DisplayName("Role reports: operations figures and lists, Sale / PT revenue on the sheet's rules")
class RoleReportIT {

    private static final long TENANT = 962L;
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired private TenantFixtures tenants;
    @Autowired private RoleReportService reports;

    private CustomerScopeFixtures world;
    private long userId;
    private long b1;
    private long b2;
    private long staff;
    private long coach;
    private LocalDate today;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        clean();
        world.seedWorld(TENANT, "t962");
        world.grantAllPermissions(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        userId = world.userId(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        b1 = world.branch1(TENANT);
        b2 = world.branch2(TENANT);
        staff = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_STAFF);
        coach = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_COACH);
        today = LocalDate.now(VN);
        signIn(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        seed();
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        clean();
    }

    /** kpi_targets is not in the shared world's clean-up and points at its employees. */
    private void clean() throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("DELETE FROM kpi_targets WHERE tenant_id = " + TENANT);
        }
        world.removeWorld(TENANT);
    }

    @Test
    @DisplayName("club: revenue without VAT and POS fee, refunds subtracted, NEW / RENEW counted once")
    void club() {
        String d = today.toString();
        RoleReportService.Club c = reports.sales(d, d, String.valueOf(b1)).club();
        assertThat(c.revenue()).isEqualTo(3_890_000);
        assertThat(c.mbs()).isEqualTo(1_990_000);
        assertThat(c.pt()).isEqualTo(1_800_000);
        assertThat(c.retail()).isEqualTo(100_000);
        assertThat(c.cash()).isEqualTo(100_000);
        assertThat(c.transfer()).isEqualTo(3_790_000);
        assertThat(c.newCount()).as("A only: D's first receipt was yesterday").isEqualTo(1);
        assertThat(c.newRevenue()).isEqualTo(1_990_000);
        assertThat(c.renewCount()).isEqualTo(1);
        assertThat(c.renewRevenue()).isEqualTo(1_800_000);
        assertThat(c.unassigned()).isEqualTo(100_000);
        assertThat(c.target()).isEqualTo(5_000_000);
    }

    @Test
    @DisplayName("Sale / PT tables: two sellers split a contract in half, each counts it, the team once")
    void sellers() {
        String d = today.toString();
        RoleReportService.Sales s = reports.sales(d, d, String.valueOf(b1));
        Map<String, RoleReportService.SellerRow> rows = s.sellers().stream()
                .collect(Collectors.toMap(RoleReportService.SellerRow::employeeId, r -> r));

        RoleReportService.SellerRow sale = rows.get(String.valueOf(staff));
        assertThat(sale.team()).isEqualTo("sale");
        assertThat(sale.revenue()).isEqualTo(1_495_000);
        assertThat(sale.newCount()).isEqualTo(1);
        assertThat(sale.newRevenue()).isEqualTo(1_495_000);
        assertThat(sale.target()).isEqualTo(5_000_000);

        RoleReportService.SellerRow pt = rows.get(String.valueOf(coach));
        assertThat(pt.team()).isEqualTo("pt");
        assertThat(pt.revenue()).isEqualTo(2_295_000);
        assertThat(pt.newCount()).isEqualTo(1);
        assertThat(pt.newRevenue()).isEqualTo(495_000);
        assertThat(pt.renewCount()).isEqualTo(1);
        assertThat(pt.renewRevenue()).isEqualTo(1_800_000);
        assertThat(pt.target()).isNull();

        assertThat(s.teams()).extracting(RoleReportService.TeamTotal::team).containsExactly("sale", "pt");
        assertThat(s.teams().getFirst().revenue()).isEqualTo(1_495_000);
        assertThat(s.teams().get(1).renewCount()).isEqualTo(1);
        assertThat(s.club().revenue()).as("teams + unassigned = club")
                .isEqualTo(s.teams().getFirst().revenue() + s.teams().get(1).revenue() + s.club().unassigned());
    }

    @Test
    @DisplayName("one person's lines: credited share per receipt line, paged")
    void sellerLines() {
        String d = today.toString();
        Paged<RoleReportService.SaleLine> p = reports.sellerLines(staff, d, d, String.valueOf(b1), 1, 2);
        assertThat(p.total()).isEqualTo(3);
        assertThat(p.totalPages()).isEqualTo(2);
        long sum = p.items().stream().mapToLong(RoleReportService.SaleLine::credited).sum()
                + reports.sellerLines(staff, d, d, String.valueOf(b1), 2, 2).items().stream()
                .mapToLong(RoleReportService.SaleLine::credited).sum();
        assertThat(sum).isEqualTo(1_495_000);
    }

    @Test
    @DisplayName("operations figures and their lists")
    void operations() {
        String d = today.toString();
        RoleReportService.Operations o = reports.operations(d, d, String.valueOf(b1));
        Map<String, Integer> n = o.metrics().stream()
                .collect(Collectors.toMap(RoleReportService.Metric::code, RoleReportService.Metric::count));
        assertThat(n).containsEntry("new-members", 1).containsEntry("renewals", 1).containsEntry("freezes", 1)
                .containsEntry("active-members", 2).containsEntry("expiring", 1).containsEntry("check-ins", 0);
        assertThat(o.revenue()).isEqualTo(3_890_000);

        Paged<RoleReportService.DetailRow> news = reports.operationsDetail("new-members", d, d, String.valueOf(b1), 1, 20);
        assertThat(news.items()).singleElement().satisfies(r -> {
            assertThat(r.note()).isEqualTo("ORD-RR-A");
            assertThat(r.staff()).contains("STAFF", "COACH");
            assertThat(r.amount()).isEqualTo(1_000_000);
        });
        assertThatThrownBy(() -> reports.operationsDetail("nope", d, d, null, 1, 20))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getStatus()).isEqualTo(404));
    }

    @Test
    @DisplayName("permissions: REPORT_OPERATION sees operations without revenue, not the sales tab")
    void permissions() throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("INSERT INTO app_role_permissions (tenant_id, role_id, permission_id) SELECT " + TENANT
                    + ", " + world.roleId(TENANT, CustomerScopeFixtures.ROLE_LEADER)
                    + ", p.id FROM permissions p WHERE p.code = 'REPORT_OPERATION' ON CONFLICT DO NOTHING");
        }
        signIn(world.principal(TENANT, CustomerScopeFixtures.ROLE_LEADER, b1));
        String d = today.toString();
        assertThat(reports.operations(d, d, null).revenue()).isNull();
        assertThatThrownBy(() -> reports.sales(d, d, String.valueOf(b1)))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getStatus()).isEqualTo(403));
        assertThatThrownBy(() -> reports.operations(d, d, String.valueOf(b2)))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getStatus()).isEqualTo(403));
    }

    @Test
    @DisplayName("a Sale sees the club block and the Sale table only, no operations tab")
    void saleView() throws Exception {
        grant(CustomerScopeFixtures.ROLE_STAFF, "REPORT_SALES");
        signIn(world.principal(TENANT, CustomerScopeFixtures.ROLE_STAFF, b1));
        String d = today.toString();
        String clb = String.valueOf(b1);

        assertThat(reports.access(clb)).isEqualTo(new RoleReportService.Access(false, true, "sale"));
        RoleReportService.Sales s = reports.sales(d, d, clb);
        assertThat(s.club().revenue()).isEqualTo(3_890_000);
        assertThat(s.sellers()).extracting(RoleReportService.SellerRow::team).containsOnly("sale");
        assertThat(s.teams()).extracting(RoleReportService.TeamTotal::team).containsExactly("sale");
        assertThat(reports.sellerLines(staff, d, d, clb, 1, 20).total()).isEqualTo(3);
        assertForbidden(() -> reports.sellerLines(coach, d, d, clb, 1, 20));
        assertForbidden(() -> reports.operations(d, d, clb));
    }

    @Test
    @DisplayName("a PT sees the operations tab, the club block and the PT table only")
    void ptView() throws Exception {
        grant(CustomerScopeFixtures.ROLE_COACH, "REPORT_OPERATION");
        signIn(world.principal(TENANT, CustomerScopeFixtures.ROLE_COACH, b1));
        String d = today.toString();
        String clb = String.valueOf(b1);

        assertThat(reports.access(clb)).isEqualTo(new RoleReportService.Access(true, true, "pt"));
        assertThat(reports.operations(d, d, clb).revenue()).isEqualTo(3_890_000);
        RoleReportService.Sales s = reports.sales(d, d, clb);
        assertThat(s.sellers()).extracting(RoleReportService.SellerRow::employeeId)
                .containsExactly(String.valueOf(coach));
        assertThat(s.teams()).extracting(RoleReportService.TeamTotal::team).containsExactly("pt");
        assertForbidden(() -> reports.sellerLines(staff, d, d, clb, 1, 20));
        assertForbidden(() -> reports.sales(d, d, String.valueOf(b2)));
    }

    @Test
    @DisplayName("REPORT_FINANCE (manager, director) sees both tabs and both tables")
    void fullView() {
        assertThat(reports.access(null)).isEqualTo(new RoleReportService.Access(true, true, null));
    }

    @Test
    @DisplayName("reversed or too long period → 400 on the field")
    void badPeriod() {
        assertThatThrownBy(() -> reports.sales(today.toString(), today.minusDays(1).toString(), null))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getStatus()).isEqualTo(400));
        assertThatThrownBy(() -> reports.operations(today.minusDays(400).toString(), today.toString(), null))
                .isInstanceOf(ProblemException.class);
    }

    // ═══════════════════════════════ Data ═══════════════════════════════

    private void grant(int role, String permission) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("INSERT INTO app_role_permissions (tenant_id, role_id, permission_id) SELECT " + TENANT
                    + ", " + world.roleId(TENANT, role) + ", p.id FROM permissions p WHERE p.code = '" + permission
                    + "' ON CONFLICT DO NOTHING");
        }
    }

    private static void assertForbidden(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getStatus()).isEqualTo(403));
    }

    private void signIn(TenantUserPrincipal p) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }

    private void seed() throws Exception {
        String noon = "TIMESTAMPTZ '" + today + " 12:00:00+07'";
        String yesterday = "TIMESTAMPTZ '" + today.minusDays(1) + " 12:00:00+07'";
        long khach = world.customerAtB1(TENANT);
        long khach2 = world.customerAtB2(TENANT);
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.execute("SELECT set_config('crm.tenant_id', '" + TENANT + "', false)");
            st.execute("SELECT set_config('crm.user_id', '" + userId + "', false)");
            long mbs = version(st, "RR-MBS", "membership", "MBS", 1_080_000);
            long pt = version(st, "RR-PT", "pt_package", "PT", 2_160_000);
            long retail = version(st, "RR-RT", "retail", "RETAIL", 108_000);

            long a = order(st, "ORD-RR-A", khach, noon);
            long ia = item(st, a, mbs, 1_080_000, "new");
            credit(st, ia, staff);
            credit(st, ia, coach);
            allocate(st, ia, pay(st, a, "receipt", 540_000, 0, noon), 540_000, 0);
            allocate(st, ia, pay(st, a, "receipt", 540_000, 10_000, noon), 540_000, 10_000);
            long ma = membership(st, "MEM-RR-A", ia, "now() + interval '300 day'");
            st.executeUpdate("INSERT INTO membership_freezes (tenant_id, membership_id, starts_at, ends_at, status,"
                    + " reason, requested_by) VALUES (" + TENANT + ", " + ma + ", " + noon + ", " + noon
                    + " + interval '30 day', 'approved', 'Đi công tác', " + userId + ")");

            long b = order(st, "ORD-RR-B", khach, noon);
            long ib = item(st, b, pt, 2_160_000, "renew");
            credit(st, ib, coach);
            long rb = pay(st, b, "receipt", 2_160_000, 0, noon);
            st.executeUpdate("INSERT INTO payments (tenant_id, receipt_no, order_id, direction, original_payment_id,"
                    + " method, amount, status, paid_at, received_by, idempotency_key, confirmed_at, confirmed_by, notes)"
                    + " VALUES (" + TENANT + ", 'RR962-REF', " + b + ", 'refund', " + rb + ", 'bank_transfer', 216000,"
                    + " 'confirmed', " + noon + ", " + userId + ", 'RR962-REF', " + noon + ", " + userId
                    + ", 'Hoàn một phần')");

            long cc = order(st, "ORD-RR-C", khach, noon);
            long ic = item(st, cc, retail, 108_000, "new");
            allocate(st, ic, pay(st, cc, "receipt", 108_000, 0, noon, "cash"), 108_000, 0);

            long dd = order(st, "ORD-RR-D", khach2, yesterday);
            long id = item(st, dd, mbs, 2_160_000, "new");
            credit(st, id, staff);
            allocate(st, id, pay(st, dd, "receipt", 1_080_000, 0, yesterday), 1_080_000, 0);
            allocate(st, id, pay(st, dd, "receipt", 1_080_000, 0, noon), 1_080_000, 0);
            membership(st, "MEM-RR-D", id, "TIMESTAMPTZ '" + today + " 23:59:00+07'");

            st.executeUpdate("INSERT INTO kpi_targets (tenant_id, branch_id, employee_id, scope, metric_code, basis,"
                    + " target_kind, period_start, period_end, target_value) VALUES (" + TENANT + ", " + b1 + ", "
                    + staff + ", 'employee', 'doanh_so_da_thu', 'cash_collected', 'target', DATE '"
                    + today.withDayOfMonth(1) + "', DATE '" + today.withDayOfMonth(today.lengthOfMonth())
                    + "', 5000000)");
        }
    }

    private long version(Statement st, String code, String type, String category, long gross) throws SQLException {
        long p = one(st, "INSERT INTO products (tenant_id, code, name, product_type, revenue_category) VALUES ("
                + TENANT + ", '" + code + "', '" + code + "', '" + type + "', '" + category + "') RETURNING id");
        return one(st, "INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from, list_price_gross,"
                + " tax_rate, duration_months, duration_days) VALUES (" + TENANT + ", " + p + ", 1,"
                + " now() - interval '400 day', " + gross + ", 0.08, 12, 0) RETURNING id");
    }

    private long order(Statement st, String no, long customer, String soldAt) throws SQLException {
        return one(st, "INSERT INTO orders (tenant_id, order_no, branch_id, customer_id, channel, status, currency,"
                + " sold_at, created_by) VALUES (" + TENANT + ", '" + no + "', " + b1 + ", " + customer
                + ", 'contract', 'confirmed', 'VND', " + soldAt + ", " + userId + ") RETURNING id");
    }

    private long item(Statement st, long order, long pv, long gross, String saleType) throws SQLException {
        long net = Math.round(gross / 1.08);
        return one(st, "INSERT INTO order_items (tenant_id, order_id, line_no, product_version_id,"
                + " description_snapshot, quantity, unit_price_gross, discount_rate, discount_amount, tax_rate,"
                + " gross_amount, tax_amount, net_amount, sale_type) VALUES (" + TENANT + ", " + order + ", 1, " + pv
                + ", 'Line " + order + "', 1, " + net + ", 0, 0, 0.08, " + gross + ", " + (gross - net) + ", " + net
                + ", '" + saleType + "') RETURNING id");
    }

    private void credit(Statement st, long item, long employee) throws SQLException {
        st.executeUpdate("INSERT INTO sales_attributions (tenant_id, order_item_id, employee_id, credit_group,"
                + " share_ratio) VALUES (" + TENANT + ", " + item + ", " + employee + ", 'SALE', 0.5)");
    }

    private long pay(Statement st, long order, String direction, long amount, long posFee, String at) throws SQLException {
        return pay(st, order, direction, amount, posFee, at, "bank_transfer");
    }

    private long pay(Statement st, long order, String direction, long amount, long posFee, String at, String method)
            throws SQLException {
        String k = "RR962-" + System.nanoTime();
        return one(st, "INSERT INTO payments (tenant_id, receipt_no, order_id, direction, method, amount, pos_fee,"
                + " status, paid_at, received_by, idempotency_key, confirmed_at, confirmed_by, notes) VALUES (" + TENANT
                + ", '" + k + "', " + order + ", '" + direction + "', '" + method + "', " + amount + ", " + posFee
                + ", 'confirmed', " + at + ", " + userId + ", '" + k + "', " + at + ", " + userId + ", "
                + "null) RETURNING id");
    }

    private void allocate(Statement st, long item, long payment, long gross, long posFee) throws SQLException {
        long net = Math.round(gross / 1.08);
        st.executeUpdate("INSERT INTO payment_allocations (tenant_id, payment_id, order_item_id, gross_amount,"
                + " tax_amount, net_amount, allocated_pos_fee) VALUES (" + TENANT + ", " + payment + ", " + item + ", "
                + gross + ", " + (gross - net) + ", " + net + ", " + posFee + ")");
    }

    private long membership(Statement st, String no, long item, String until) throws SQLException {
        return one(st, "INSERT INTO memberships (tenant_id, membership_no, order_item_id, status, activated_at,"
                + " valid_from, valid_until, max_participants_snapshot, activation_payment_ratio_snapshot,"
                + " cancel_cutoff_minutes_snapshot, deduct_late_cancel_snapshot, deduct_no_show_snapshot) VALUES ("
                + TENANT + ", '" + no + "', " + item + ", 'active', now() - interval '10 day',"
                + " now() - interval '10 day', " + until + ", 1, 1, 0, false, false) RETURNING id");
    }

    private static long one(Statement st, String sql) throws SQLException {
        try (ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }
}
