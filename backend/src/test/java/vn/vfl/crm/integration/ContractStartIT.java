package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.membership.ContractStartService;
import vn.vfl.crm.service.membership.MembershipActivationService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/** Contract start date rule (bug log row 16/17, V89) on a real database. */
@RequiresTestDatabase
@DisplayName("Contract start date: director approval and early activation")
class ContractStartIT {

    private static final long TENANT = 988L;

    @Autowired private TenantFixtures tenants;
    @Autowired private ContractStartService service;
    @Autowired private MembershipActivationService activation;

    private CustomerScopeFixtures world;
    private long admin;
    private long b1;
    private long customer;
    private long serviceType;
    private int seq;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        cleanup();
        world.seedWorld(TENANT, "t988");
        world.grantAllPermissions(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        world.grantAllPermissions(TENANT, CustomerScopeFixtures.ROLE_DIRECTOR);
        admin = world.userId(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        b1 = world.branch1(TENANT);
        customer = world.customerAtB1(TENANT);
        sql("UPDATE tenants SET settings = jsonb_set(settings, '{membership}', coalesce(settings->'membership', '{}')"
                + " || '{\"activation\": {\"configured\": true, \"startDateRule\": \"ACTIVATION_TIME\","
                + " \"contractRequired\": false, \"debtBlocksActivation\": false, \"autoStartDays\": 30}}')"
                + " WHERE id = " + TENANT);
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            context(st);
            serviceType = one(st, "INSERT INTO service_types (tenant_id, code, name, is_active) VALUES ("
                    + TENANT + ", 'GYM988', 'Gym', true) RETURNING id");
        }
    }

    @AfterEach
    void tearDown() throws Exception {
        SecurityContextHolder.clearContext();
        cleanup();
    }

    @Test
    @DisplayName("Far start date waits for the director; approving schedules it on that date")
    void approve() throws Exception {
        OffsetDateTime start = OffsetDateTime.now().plusDays(60);
        long[] p = waitingPackage(start);
        actAs(CustomerScopeFixtures.ROLE_DIRECTOR);

        var page = service.pending(1, 20);
        assertThat(page.total()).isEqualTo(1);
        assertThat(page.items().get(0).orderItemId()).isEqualTo(String.valueOf(p[0]));

        var res = service.approve(p[0], new ContractStartService.Decision("Khách đi công tác"));
        assertThat(res.status()).isEqualTo("approved");
        assertThat(res.stillWaiting()).isNull();
        assertThat(text("SELECT status FROM memberships WHERE id = " + p[1])).isEqualTo("scheduled");
        assertThat(Duration.between(start, ts("SELECT valid_from FROM memberships WHERE id = " + p[1])).abs().toSeconds())
                .isLessThan(1);
        assertThat(service.pending(1, 20).total()).isZero();
        assertThatThrownBy(() -> service.approve(p[0], null))
                .isInstanceOfSatisfying(ProblemException.class, e -> assertThat(e.getStatus()).isEqualTo(409));
    }

    @Test
    @DisplayName("Rejecting needs a note and drops the date: the package starts 30 days after signing")
    void reject() throws Exception {
        long[] p = waitingPackage(OffsetDateTime.now().plusDays(60));
        actAs(CustomerScopeFixtures.ROLE_DIRECTOR);

        assertThatThrownBy(() -> service.reject(p[0], new ContractStartService.Decision(" ")))
                .isInstanceOfSatisfying(ProblemException.class, e -> assertThat(e.getErrors()).containsKey("note"));

        service.reject(p[0], new ContractStartService.Decision("Quá xa, theo luật 30 ngày"));
        assertThat(text("SELECT start_approval_status || '|' || coalesce(requested_start_at::text, '-')"
                + " FROM order_items WHERE id = " + p[0])).isEqualTo("rejected|-");
        assertThat(text("SELECT status FROM memberships WHERE id = " + p[1])).isEqualTo("scheduled");
        // No contract row: the signing date falls back to now.
        assertThat(Duration.between(OffsetDateTime.now(), ts("SELECT valid_from FROM memberships WHERE id = " + p[1]))
                .toDays()).isCloseTo(30, within(1L));
    }

    @Test
    @DisplayName("Only directors decide; the desk activates a waiting package early from today")
    void permissionsAndEarlyActivation() throws Exception {
        long[] p = waitingPackage(OffsetDateTime.now().plusDays(60));
        actAs(CustomerScopeFixtures.ROLE_LEADER);
        assertThatThrownBy(() -> service.approve(p[0], null))
                .isInstanceOfSatisfying(ProblemException.class, e -> assertThat(e.getStatus()).isEqualTo(403));

        actAs(CustomerScopeFixtures.ROLE_ADMIN);
        var m = activation.activateEarly(p[1]);
        assertThat(m.getStatus()).isEqualTo("active");
        assertThat(Duration.between(OffsetDateTime.now(), m.getValidFrom()).abs().toMinutes()).isLessThan(5);
        assertThat(text("SELECT coalesce(start_approval_status, '-') FROM order_items WHERE id = " + p[0])).isEqualTo("-");
        assertThat(service.pending(1, 20).total()).isZero();
    }

    @Test
    @DisplayName("The bell tells the director, opens the contract, and closes once decided")
    void bell() throws Exception {
        long[] p = waitingPackage(OffsetDateTime.now().plusDays(60));
        bellJob.sinh(TENANT);
        long director = world.userId(TENANT, CustomerScopeFixtures.ROLE_DIRECTOR);
        String open = "SELECT count(*) FROM notifications WHERE tenant_id = " + TENANT
                + " AND event_code = 'duyet.ngay_bat_dau' AND entity_type = 'contract' AND entity_id = " + p[2]
                + " AND resolved_at IS NULL";
        assertThat(text(open + " AND recipient_user_id = " + director)).isEqualTo("1");
        assertThat(text(open + " AND recipient_user_id = " + world.userId(TENANT, CustomerScopeFixtures.ROLE_LEADER)))
                .isEqualTo("0");

        actAs(CustomerScopeFixtures.ROLE_DIRECTOR);
        service.approve(p[0], null);
        assertThat(text(open)).isEqualTo("0");
    }

    @Autowired private vn.vfl.crm.service.thongbao.ThongBaoJobService bellJob;

    // ═══════════════════════════════ Helpers ═══════════════════════════════

    private void actAs(int role) {
        TenantUserPrincipal p = world.principal(TENANT, role);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }

    /**
     * A fully paid 1-month package whose line asks to start on {@code start}, after one activation attempt
     * (as the payment confirmation would make): pending, waiting for the director.
     *
     * @return order item id, membership id, contract id
     */
    private long[] waitingPackage(OffsetDateTime start) throws Exception {
        long item;
        long membership;
        long contract;
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            context(st);
            String no = "IT988-" + (++seq);
            long product = one(st, "INSERT INTO products (tenant_id, code, name, product_type, revenue_category)"
                    + " VALUES (" + TENANT + ", 'MBS-" + no + "', 'MBS', 'membership', 'MBS') RETURNING id");
            long pv = one(st, "INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from,"
                    + " list_price_gross, tax_rate, duration_months, duration_days) VALUES (" + TENANT + ", " + product
                    + ", 1, now() - interval '10 day', 1000000, 0, 1, 0) RETURNING id");
            long order = one(st, "INSERT INTO orders (tenant_id, order_no, branch_id, customer_id, channel, status, currency,"
                    + " created_by) VALUES (" + TENANT + ", '" + no + "', " + b1 + ", " + customer
                    + ", 'contract', 'confirmed', 'VND', " + admin + ") RETURNING id");
            contract = one(st, "INSERT INTO contracts (tenant_id, contract_no, contract_type, order_id) VALUES ("
                    + TENANT + ", 'HD-" + no + "', 'new', " + order + ") RETURNING id");
            item = one(st, "INSERT INTO order_items (tenant_id, order_id, line_no, product_version_id,"
                    + " description_snapshot, quantity, unit_price_gross, discount_rate, discount_amount, tax_rate,"
                    + " gross_amount, tax_amount, net_amount, requested_start_at) VALUES (" + TENANT + ", " + order + ", 1, "
                    + pv + ", 'MBS', 1, 1000000, 0, 0, 0, 1000000, 0, 1000000, '" + start + "') RETURNING id");
            membership = one(st, "INSERT INTO memberships (tenant_id, membership_no, order_item_id, status,"
                    + " max_participants_snapshot, activation_payment_ratio_snapshot,"
                    + " cancel_cutoff_minutes_snapshot, deduct_late_cancel_snapshot, deduct_no_show_snapshot) VALUES ("
                    + TENANT + ", '" + no + "', " + item + ", 'pending', 1, 0, 0, false, false) RETURNING id");
            st.executeUpdate("INSERT INTO membership_entitlements (tenant_id, membership_id, service_type_id, usage_kind,"
                    + " is_unlimited) VALUES (" + TENANT + ", " + membership + ", " + serviceType + ", 'access', true)");
            st.executeUpdate("INSERT INTO membership_participants (tenant_id, membership_id, customer_id, is_bearer,"
                    + " valid_from) VALUES (" + TENANT + ", " + membership + ", " + customer + ", false, now())");
        }
        actAs(CustomerScopeFixtures.ROLE_ADMIN);
        String why = firstAttempt(membership);
        assertThat(why).as("first activation attempt").contains("chờ Giám đốc duyệt");
        assertThat(text("SELECT start_approval_status FROM order_items WHERE id = " + item)).isEqualTo("pending");
        SecurityContextHolder.clearContext();
        return new long[] {item, membership, contract};
    }

    @Autowired private vn.vfl.crm.repository.MembershipRepository memberships;
    @Autowired private org.springframework.transaction.PlatformTransactionManager transactionManager;

    /** The payment-time activation, as the confirmation service runs it: inside one transaction. */
    private String firstAttempt(long id) {
        TenantUserPrincipal p = world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        return new org.springframework.transaction.support.TransactionTemplate(transactionManager).execute(s -> {
            em.createNativeQuery("SELECT set_config('crm.tenant_id', :t, true)")
                    .setParameter("t", String.valueOf(TENANT)).getSingleResult();
            return activation.kichHoatSauThanhToan(p, memberships.findByTenantIdAndId(TENANT, id).orElseThrow());
        });
    }

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager em;

    private void sql(String s) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            context(st);
            st.executeUpdate(s);
        }
    }

    private String text(String s) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement(); ResultSet rs = st.executeQuery(s)) {
            rs.next();
            return rs.getString(1);
        }
    }

    private OffsetDateTime ts(String s) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement(); ResultSet rs = st.executeQuery(s)) {
            rs.next();
            return rs.getObject(1, OffsetDateTime.class);
        }
    }

    private void cleanup() throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            for (String s : List.of(
                    "DELETE FROM membership_entitlements WHERE tenant_id = " + TENANT,
                    "DELETE FROM service_types WHERE tenant_id = " + TENANT)) {
                try {
                    st.executeUpdate(s);
                } catch (SQLException ignored) {
                    // Table not in this schema.
                }
            }
        }
        world.removeWorld(TENANT);
    }

    private void context(Statement st) throws SQLException {
        st.execute("SELECT set_config('crm.tenant_id', '" + TENANT + "', false)");
        st.execute("SELECT set_config('crm.user_id', '" + admin + "', false)");
    }

    private static long one(Statement st, String s) throws SQLException {
        try (ResultSet rs = st.executeQuery(s)) {
            rs.next();
            return rs.getLong(1);
        }
    }
}
