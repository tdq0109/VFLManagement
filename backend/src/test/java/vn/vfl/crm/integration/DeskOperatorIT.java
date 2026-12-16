package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import vn.vfl.crm.dto.desk.DeskViews;
import vn.vfl.crm.exception.FieldValidationException;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.desk.DeskOperatorContext;
import vn.vfl.crm.service.desk.DeskOperatorService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Desk account (V87): the receptionist signs in with their own login at the start of a scheduled shift and is
 * on duty on that computer until the shift ends; audit lines carry them as operator.
 */
@RequiresTestDatabase
@DisplayName("Desk account: receptionist on duty")
class DeskOperatorIT {

    private static final long TENANT = 979L;
    private static final String PASSWORD = "mat-khau-ca-1";

    @Autowired private TenantFixtures tenants;
    @Autowired private DeskOperatorService desk;
    @Autowired private DeskOperatorContext operators;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private StringRedisTemplate redis;

    private CustomerScopeFixtures world;
    private long b1;
    private long deskUser;
    private long staff;
    private OffsetDateTime shiftEnd;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        world.removeWorld(TENANT);
        world.seedWorld(TENANT, "t979");
        /* STAFF works the desk (SHIFT_OPEN_CLOSE); COACH does not. */
        world.grantAllPermissions(TENANT, CustomerScopeFixtures.ROLE_STAFF);
        b1 = world.branch1(TENANT);
        staff = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_STAFF);
        long coach = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_COACH);
        deskUser = TENANT * 100 + 40;

        String hash = passwordEncoder.encode(PASSWORD);
        admin("UPDATE users SET password_hash = '" + hash + "' WHERE tenant_id = " + TENANT);
        admin("INSERT INTO users (id, tenant_id, login, is_active, desk_branch_id) VALUES (" + deskUser + ", "
                + TENANT + ", 'quay-b1', true, " + b1 + ")");

        OffsetDateTime now = OffsetDateTime.now().truncatedTo(ChronoUnit.SECONDS);
        shiftEnd = now.plusHours(3);
        shift(staff, now.minusHours(1), shiftEnd);
        shift(coach, now.minusHours(1), shiftEnd);

        redis.delete("desk_operator_fail:" + TENANT + ":" + deskUser);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        signIn(deskPrincipal());
    }

    @AfterEach
    void cleanup() throws Exception {
        RequestContextHolder.resetRequestAttributes();
        SecurityContextHolder.clearContext();
        world.removeWorld(TENANT);
    }

    @Test
    @DisplayName("roster lists who has a shift now and works the desk; nobody is on duty yet")
    void roster() {
        DeskViews.Roster r = desk.roster();
        assertThat(r.locationId()).isEqualTo(String.valueOf(b1));
        assertThat(r.operator()).isNull();
        assertThat(r.onShift()).extracting(DeskViews.OnShift::employeeId).containsExactly(String.valueOf(staff));
    }

    @Test
    @DisplayName("the receptionist signs in, is on duty until the shift ends, and audit lines carry them")
    void startAndEnd() throws Exception {
        DeskViews.Started started = desk.start(new DeskViews.StartInput(login(CustomerScopeFixtures.ROLE_STAFF),
                PASSWORD));
        assertThat(started.operator().employeeId()).isEqualTo(String.valueOf(staff));
        assertThat(Instant.parse(started.operator().until())).isEqualTo(shiftEnd.toInstant());
        assertThat(operatorOf("DESK_OPERATOR_START")).isEqualTo(staff);

        /* A later request from the same computer sends the token back. */
        onNewRequest(started.token());
        assertThat(desk.roster().operator().employeeId()).isEqualTo(String.valueOf(staff));
        desk.end();
        assertThat(operatorOf("DESK_OPERATOR_END")).isEqualTo(staff);

        onNewRequest(started.token());
        assertThat(desk.roster().operator()).isNull();
    }

    @Test
    @DisplayName("a token is only good for the desk account that started it; personal accounts get 403")
    void tokenBoundToDeskAccount() {
        DeskViews.Started started = desk.start(new DeskViews.StartInput(login(CustomerScopeFixtures.ROLE_STAFF),
                PASSWORD));
        onNewRequest(started.token());
        signIn(world.principal(TENANT, CustomerScopeFixtures.ROLE_STAFF, b1));
        assertThat(operators.current()).isNull();
        assertThatThrownBy(() -> desk.roster())
                .isInstanceOf(ProblemException.class).extracting("status").isEqualTo(403);
    }

    @Test
    @DisplayName("wrong password is a field error; five wrong tries lock the desk for a while")
    void wrongPassword() {
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> desk.start(new DeskViews.StartInput(login(CustomerScopeFixtures.ROLE_STAFF),
                    "sai-mat-khau")))
                    .isInstanceOf(FieldValidationException.class);
        }
        assertThatThrownBy(() -> desk.start(new DeskViews.StartInput(login(CustomerScopeFixtures.ROLE_STAFF),
                PASSWORD)))
                .isInstanceOf(ProblemException.class).extracting("status").isEqualTo(429);
    }

    @Test
    @DisplayName("someone without a desk role at the club, or without a shift now, cannot go on duty")
    void notOnShift() throws Exception {
        assertThatThrownBy(() -> desk.start(new DeskViews.StartInput(login(CustomerScopeFixtures.ROLE_COACH),
                PASSWORD)))
                .isInstanceOf(ProblemException.class).extracting("code").isEqualTo("NOT_ON_SHIFT");

        admin("UPDATE employee_shifts SET status = 'cancelled' WHERE tenant_id = " + TENANT
                + " AND employee_id = " + staff);
        assertThatThrownBy(() -> desk.start(new DeskViews.StartInput(login(CustomerScopeFixtures.ROLE_STAFF),
                PASSWORD)))
                .isInstanceOf(ProblemException.class).extracting("code").isEqualTo("NOT_ON_SHIFT");
    }

    private String login(int roleSlot) {
        return world.principal(TENANT, roleSlot).getLogin();
    }

    private TenantUserPrincipal deskPrincipal() {
        return new TenantUserPrincipal(deskUser, "quay-b1", null, true,
                List.of(new TenantUserPrincipal.TenantInfo(TENANT, "t979", "Tenant " + TENANT)),
                TENANT, "t979", Set.of("STAFF"), Set.of(), Map.of(b1, Set.of("STAFF")));
    }

    private void onNewRequest(String token) {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader(DeskOperatorContext.HEADER, token);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(req));
    }

    private void shift(long employeeId, OffsetDateTime start, OffsetDateTime end) throws Exception {
        admin("INSERT INTO employee_shifts (tenant_id, employee_id, branch_id, starts_at, ends_at, assigned_by)"
                + " VALUES (" + TENANT + ", " + employeeId + ", " + b1 + ", '" + start + "', '" + end + "', "
                + world.userId(TENANT, CustomerScopeFixtures.ROLE_ADMIN) + ")");
    }

    private Long operatorOf(String action) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT operator_employee_id FROM audit_logs WHERE tenant_id = " + TENANT
                     + " AND action = '" + action + "' ORDER BY id DESC LIMIT 1")) {
            return rs.next() ? (Long) rs.getObject(1) : null;
        }
    }

    private void signIn(TenantUserPrincipal p) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }

    private void admin(String sql) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.executeUpdate(sql);
        }
    }
}
