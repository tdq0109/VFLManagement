package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.hr.EmployeeHrViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.hr.EmployeePayTermService;
import vn.vfl.crm.service.hr.EmployeePositionService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Positions with rank and direct manager (UC-NS-03) and pay terms by effective date (UC-NS-04) on the real schema
 * with RLS.
 */
@RequiresTestDatabase
@DisplayName("Employee HR: positions, direct manager, pay terms")
class EmployeeHrIT {

    private static final long TENANT = 967L;
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired private TenantFixtures tenants;
    @Autowired private EmployeePositionService positions;
    @Autowired private EmployeePayTermService payTerms;

    private CustomerScopeFixtures world;
    private long b1;
    private long b2;
    private String staff;
    private String leader;
    private String pt;
    private String sale;
    private LocalDate today;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        admin("DELETE FROM payroll_periods WHERE tenant_id = " + TENANT);
        admin("DELETE FROM compensation_terms WHERE tenant_id = " + TENANT);
        admin("DELETE FROM employee_job_roles WHERE tenant_id = " + TENANT);
        admin("DELETE FROM job_roles WHERE tenant_id = " + TENANT);
        world.removeWorld(TENANT);
        world.seedWorld(TENANT, "t967");
        world.grantAllPermissions(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        b1 = world.branch1(TENANT);
        b2 = world.branch2(TENANT);
        staff = String.valueOf(world.employeeId(TENANT, CustomerScopeFixtures.ROLE_STAFF));
        leader = String.valueOf(world.employeeId(TENANT, CustomerScopeFixtures.ROLE_LEADER));
        pt = String.valueOf(number("INSERT INTO job_roles (tenant_id, code, name) VALUES (" + TENANT
                + ", 'PT', 'PT') RETURNING id"));
        sale = String.valueOf(number("INSERT INTO job_roles (tenant_id, code, name) VALUES (" + TENANT
                + ", 'SALE', 'Sale') RETURNING id"));
        today = LocalDate.now(VN);
        signIn(world.principalWithAuthorities(TENANT, CustomerScopeFixtures.ROLE_ADMIN,
                java.util.Set.of("HR_VIEW", "HR_MANAGE", "PAYROLL_VIEW")));
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        admin("DELETE FROM payroll_periods WHERE tenant_id = " + TENANT);
        admin("DELETE FROM compensation_terms WHERE tenant_id = " + TENANT);
        admin("DELETE FROM employee_job_roles WHERE tenant_id = " + TENANT);
        admin("DELETE FROM job_roles WHERE tenant_id = " + TENANT);
        world.removeWorld(TENANT);
    }

    @Test
    @DisplayName("positions: first is primary, rank only for PT, same position later closes the old one, ending the primary moves it")
    void positions() throws Exception {
        var list = positions.add(staff, new EmployeeHrViews.NewPosition(pt, String.valueOf(b1), "Senior", leader,
                null, null));
        assertThat(list.canEdit()).isTrue();
        assertThat(list.items()).singleElement().satisfies(p -> {
            assertThat(p.primary()).isTrue();
            assertThat(p.rank()).isEqualTo("senior");
            assertThat(p.managerId()).isEqualTo(leader);
        });

        list = positions.add(staff, new EmployeeHrViews.NewPosition(sale, String.valueOf(b2), null, null, null, null));
        assertThat(list.items()).filteredOn(EmployeeHrViews.Position::primary).hasSize(1);
        assertThat(number("SELECT count(*) FROM user_branch_roles WHERE user_id = "
                + world.userId(TENANT, CustomerScopeFixtures.ROLE_STAFF) + " AND branch_id = " + b2))
                .as("club access follows the new position").isEqualTo(1);

        assertThatThrownBy(() -> positions.add(staff, new EmployeeHrViews.NewPosition(sale, String.valueOf(b1),
                "junior", null, null, null)))
                .isInstanceOf(ProblemException.class).extracting("status").isEqualTo(400);

        String salePos = list.items().stream().filter(p -> p.jobRoleId().equals(sale)).findFirst().orElseThrow().id();
        list = positions.change(staff, salePos, new EmployeeHrViews.PositionChange(null, null, true));
        assertThat(list.items()).filteredOn(EmployeeHrViews.Position::primary)
                .extracting(EmployeeHrViews.Position::id).containsExactly(salePos);

        String later = today.plusDays(10).toString();
        list = positions.add(staff, new EmployeeHrViews.NewPosition(pt, String.valueOf(b1), "master", leader, later,
                null));
        assertThat(list.items()).filteredOn(p -> p.jobRoleId().equals(pt)).hasSize(2)
                .anySatisfy(p -> assertThat(p.validTo()).isEqualTo(today.plusDays(9).toString()))
                .anySatisfy(p -> assertThat(p.validFrom()).isEqualTo(later));

        list = positions.end(staff, salePos, new EmployeeHrViews.PositionEnd(today.toString()));
        assertThat(list.items()).filteredOn(EmployeeHrViews.Position::primary).singleElement()
                .satisfies(p -> assertThat(p.validFrom()).isEqualTo(later));
    }

    @Test
    @DisplayName("direct manager: not the employee, not terminated, no loop")
    void directManager() throws Exception {
        assertThatThrownBy(() -> positions.add(staff, new EmployeeHrViews.NewPosition(sale, String.valueOf(b1), null,
                staff, null, null)))
                .isInstanceOf(ProblemException.class).extracting("code").isEqualTo("MANAGER_INVALID");

        positions.add(leader, new EmployeeHrViews.NewPosition(sale, String.valueOf(b1), null, staff, null, null));
        assertThatThrownBy(() -> positions.add(staff, new EmployeeHrViews.NewPosition(sale, String.valueOf(b1), null,
                leader, null, null)))
                .as("staff → leader → staff is a loop")
                .isInstanceOf(ProblemException.class).extracting("code").isEqualTo("MANAGER_INVALID");

        long coach = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_COACH);
        admin("UPDATE employees SET employment_status = 'terminated', end_date = current_date WHERE id = " + coach);
        assertThatThrownBy(() -> positions.add(staff, new EmployeeHrViews.NewPosition(sale, String.valueOf(b1), null,
                String.valueOf(coach), null, null)))
                .isInstanceOf(ProblemException.class).extracting("code").isEqualTo("MANAGER_INVALID");
    }

    @Test
    @DisplayName("pay terms: new row closes the previous one, same date corrects, no backdating, closed period refused")
    void payTerms() throws Exception {
        var list = payTerms.add(staff, new EmployeeHrViews.NewPayTerm("2026-01-01", "official", "monthly", 10_000_000L,
                5_350_000L, 26.0, null, null, null, null));
        assertThat(list.items()).hasSize(1);

        list = payTerms.add(staff, new EmployeeHrViews.NewPayTerm("2026-02-01", "part_time", "daily", 300_000L, null,
                null, "percent", null, 0.5, 200_000L));
        assertThat(list.items()).hasSize(2);
        assertThat(list.items().get(1).validUntil()).isEqualTo("2026-01-31");
        assertThat(list.items().getFirst().ptSessionPercent()).isEqualTo(0.5);
        assertThat(list.items().getFirst().classRate()).isEqualTo(200_000L);

        list = payTerms.add(staff, new EmployeeHrViews.NewPayTerm("2026-02-01", "part_time", "daily", 320_000L, null,
                null, "fixed", 250_000L, null, null));
        assertThat(list.items()).as("same date corrects the latest row").hasSize(2);
        assertThat(list.items().getFirst().baseAmount()).isEqualTo(320_000L);
        assertThat(list.items().getFirst().ptSessionPercent()).isNull();

        assertThatThrownBy(() -> payTerms.add(staff, new EmployeeHrViews.NewPayTerm("2025-12-01", null, "monthly",
                1L, null, null, null, null, null, null)))
                .isInstanceOf(ProblemException.class).extracting("status").isEqualTo(400);
        assertThatThrownBy(() -> payTerms.add(staff, new EmployeeHrViews.NewPayTerm("2026-03-01", null, "hourly",
                1L, null, null, "fixed", null, null, null)))
                .isInstanceOf(ProblemException.class).extracting("errors").asString()
                .contains("payBasis").contains("ptSessionRate");

        admin("INSERT INTO payroll_periods (tenant_id, period_code, starts_on, ends_on, status) VALUES (" + TENANT
                + ", '2026-03', DATE '2026-03-01', DATE '2026-03-31', 'closed')");
        assertThatThrownBy(() -> payTerms.add(staff, new EmployeeHrViews.NewPayTerm("2026-03-15", null, "monthly",
                1L, null, null, null, null, null, null)))
                .isInstanceOf(ProblemException.class).extracting("code").isEqualTo("PERIOD_CLOSED");

        signIn(world.principal(TENANT, CustomerScopeFixtures.ROLE_STAFF));
        assertThatThrownBy(() -> payTerms.list(leader)).isInstanceOf(AccessDeniedException.class);
    }

    /* ─────────────── helpers ─────────────── */

    private void signIn(TenantUserPrincipal p) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }

    private void admin(String sql) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.executeUpdate(sql);
        }
    }

    private long number(String sql) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }
}
