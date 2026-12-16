package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.lichpt.FocViews;
import vn.vfl.crm.dto.lichpt.LichPtViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.lichpt.FocGrantService;
import vn.vfl.crm.service.lichpt.LichPtService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/** Company-gifted PT sessions (FOC, V87) on a real database. */
@RequiresTestDatabase
@DisplayName("FOC: company-gifted PT sessions")
class FocGrantIT {

    private static final long TENANT = 989L;
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired private TenantFixtures tenants;
    @Autowired private FocGrantService foc;
    @Autowired private LichPtService lichPt;

    private CustomerScopeFixtures world;
    private long admin;
    private long b1;
    private long member;
    private long nonMember;
    private long coach;
    private int orderSeq;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        cleanup();
        world.seedWorld(TENANT, "t989");
        world.grantAllPermissions(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        world.grantAllPermissions(TENANT, CustomerScopeFixtures.ROLE_DIRECTOR);
        admin = world.userId(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        b1 = world.branch1(TENANT);
        member = world.customerAtB1(TENANT);
        nonMember = world.customerAtB2(TENANT);
        coach = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_COACH);
        sql("INSERT INTO service_types (tenant_id, code, name, is_active) VALUES (" + TENANT + ", 'PT989', 'PT', true)");
        sql("INSERT INTO job_roles (tenant_id, code, name) VALUES (" + TENANT + ", 'PT', 'PT') ON CONFLICT DO NOTHING");
        sql("INSERT INTO employee_job_roles (tenant_id, employee_id, job_role_id, branch_id, valid_from)"
                + " SELECT " + TENANT + ", " + coach + ", id, " + b1 + ", current_date - 30 FROM job_roles"
                + " WHERE tenant_id = " + TENANT + " AND code = 'PT'");
        runningMembership(member);
    }

    @AfterEach
    void tearDown() throws Exception {
        SecurityContextHolder.clearContext();
        cleanup();
    }

    @Test
    @DisplayName("Director grants FOC sessions: a 0đ PT package, bookings typed foc, teaching fee snapshotted on completion")
    void grantBookComplete() throws Exception {
        sql("UPDATE tenants SET settings = jsonb_set(settings, '{membership}', coalesce(settings->'membership', '{}')"
                + " || '{\"focTeachingFee\": 150000}') WHERE id = " + TENANT);
        actAs(CustomerScopeFixtures.ROLE_DIRECTOR);

        FocViews.FocGrant g = foc.grant(new FocViews.GrantInput(String.valueOf(member), String.valueOf(b1), 3,
                "Bù buổi HLV nghỉ"));
        assertThat(g.sessions()).isEqualTo(3);
        assertThat(g.available()).isEqualTo(3);
        assertThat(g.status()).isEqualTo("active");
        assertThat(g.canManage()).isTrue();
        assertThat(Duration.between(OffsetDateTime.now(), OffsetDateTime.parse(g.validUntil())).toDays())
                .isCloseTo(12, within(1L));
        assertThat(soLong("SELECT count(*) FROM orders o JOIN order_items i ON i.order_id = o.id"
                + " JOIN memberships m ON m.order_item_id = i.id WHERE m.id = " + g.membershipId()
                + " AND o.order_kind = 'foc' AND i.gross_amount = 0")).isEqualTo(1);
        assertThat(foc.listForCustomer(String.valueOf(member))).extracting(FocViews.FocGrant::id).containsExactly(g.id());

        var pkg = lichPt.goiPt(String.valueOf(b1), null, null, false).stream()
                .filter(x -> x.membershipId().equals(g.membershipId())).findFirst().orElseThrow();
        LocalDate tomorrow = LocalDate.now(VN).plusDays(1);
        var booking = lichPt.datLich(new LichPtViews.DatLich(pkg.entitlementId(), null, String.valueOf(coach),
                tomorrow.atTime(9, 0).atZone(VN).toOffsetDateTime().toString(), 60, null, null, null));
        assertThat(booking.loaiBuoi()).isEqualTo("foc");

        actAs(CustomerScopeFixtures.ROLE_ADMIN);
        lichPt.override(booking.id(), new LichPtViews.Override("completed", "tru", "Kiểm thử phí dạy FOC"));
        assertThat(soLong("SELECT foc_teaching_fee FROM bookings WHERE id = " + booking.id())).isEqualTo(150_000L);
        // Changed to no-show: no teaching fee.
        lichPt.override(booking.id(), new LichPtViews.Override("no_show", "giu", "Khách thực ra không tới"));
        assertThat(soLong("SELECT count(*) FROM bookings WHERE id = " + booking.id()
                + " AND foc_teaching_fee IS NULL")).isEqualTo(1);
    }

    @Test
    @DisplayName("Adjusting sessions: cannot go below used or booked, adding extends 4 days each")
    void adjust() throws Exception {
        actAs(CustomerScopeFixtures.ROLE_DIRECTOR);
        FocViews.FocGrant g = foc.grant(new FocViews.GrantInput(String.valueOf(member), String.valueOf(b1), 2,
                "Khách VIP"));
        var pkg = lichPt.goiPt(String.valueOf(b1), null, null, false).stream()
                .filter(x -> x.membershipId().equals(g.membershipId())).findFirst().orElseThrow();
        LocalDate tomorrow = LocalDate.now(VN).plusDays(1);
        for (int hour : new int[] {9, 13}) {
            lichPt.datLich(new LichPtViews.DatLich(pkg.entitlementId(), null, String.valueOf(coach),
                    tomorrow.atTime(hour, 0).atZone(VN).toOffsetDateTime().toString(), 60, null, null, null));
        }

        assertThatThrownBy(() -> foc.adjust(g.id(), new FocViews.AdjustInput(0, "Giảm")))
                .isInstanceOf(ProblemException.class).hasMessageContaining("chưa hợp lệ");
        // Both sessions are booked: none can be taken away.
        assertThatThrownBy(() -> foc.adjust(g.id(), new FocViews.AdjustInput(1, "Tặng nhầm một buổi")))
                .isInstanceOfSatisfying(ProblemException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(409);
                    assertThat(e.getErrors()).containsKey("sessions");
                });

        FocViews.FocGrant up = foc.adjust(g.id(), new FocViews.AdjustInput(4, "Tặng thêm"));
        assertThat(up.sessions()).isEqualTo(4);
        assertThat(up.available()).isEqualTo(2);
        assertThat(Duration.between(OffsetDateTime.parse(g.validUntil()), OffsetDateTime.parse(up.validUntil())).toDays())
                .isEqualTo(8);

        FocViews.FocGrant down = foc.adjust(g.id(), new FocViews.AdjustInput(2, "Thu lại hai buổi"));
        assertThat(down.sessions()).isEqualTo(2);
        assertThat(down.available()).isZero();
        assertThat(down.validUntil()).isEqualTo(up.validUntil());
        assertThat(soLong("SELECT count(*) FROM usage_ledger u JOIN membership_entitlements e ON e.id = u.entitlement_id"
                + " WHERE e.membership_id = " + g.membershipId() + " AND u.entry_type = 'adjustment'")).isEqualTo(2);
        assertThatThrownBy(() -> foc.adjust(g.id(), new FocViews.AdjustInput(2, "x")))
                .isInstanceOf(ProblemException.class).hasMessageContaining("không đổi");
    }

    @Test
    @DisplayName("Refused: no running package, no permission, missing reason")
    void refused() throws Exception {
        actAs(CustomerScopeFixtures.ROLE_DIRECTOR);
        assertThatThrownBy(() -> foc.grant(new FocViews.GrantInput(String.valueOf(nonMember), String.valueOf(b1), 2,
                "Thử")))
                .isInstanceOfSatisfying(ProblemException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(409);
                    assertThat(e.getErrors()).containsKey("customerId");
                });
        assertThatThrownBy(() -> foc.grant(new FocViews.GrantInput(String.valueOf(member), String.valueOf(b1), 2, " ")))
                .isInstanceOfSatisfying(ProblemException.class, e -> assertThat(e.getErrors()).containsKey("reason"));

        actAs(CustomerScopeFixtures.ROLE_LEADER);
        assertThatThrownBy(() -> foc.grant(new FocViews.GrantInput(String.valueOf(member), String.valueOf(b1), 2,
                "Thử")))
                .isInstanceOfSatisfying(ProblemException.class, e -> assertThat(e.getStatus()).isEqualTo(403));
    }

    // ═══════════════════════════════ Helpers ═══════════════════════════════

    private void actAs(int role) {
        TenantUserPrincipal p = world.principal(TENANT, role);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }

    /** A paid, active membership package at club 1 (no PT sessions). */
    private void runningMembership(long customer) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            context(st);
            long product = one(st, "INSERT INTO products (tenant_id, code, name, product_type, revenue_category)"
                    + " VALUES (" + TENANT + ", 'MBS-989', 'MBS', 'membership', 'MBS') RETURNING id");
            long pv = one(st, "INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from,"
                    + " list_price_gross, tax_rate, duration_months, duration_days) VALUES (" + TENANT + ", " + product
                    + ", 1, now() - interval '400 day', 1000000, 0, 12, 0) RETURNING id");
            String no = "IT989-" + (++orderSeq);
            long order = one(st, "INSERT INTO orders (tenant_id, order_no, branch_id, customer_id, channel, status, currency,"
                    + " created_by) VALUES (" + TENANT + ", '" + no + "', " + b1 + ", " + customer
                    + ", 'contract', 'confirmed', 'VND', " + admin + ") RETURNING id");
            long item = one(st, "INSERT INTO order_items (tenant_id, order_id, line_no, product_version_id,"
                    + " description_snapshot, quantity, unit_price_gross, discount_rate, discount_amount, tax_rate,"
                    + " gross_amount, tax_amount, net_amount) VALUES (" + TENANT + ", " + order + ", 1, " + pv
                    + ", 'MBS', 1, 1000000, 0, 0, 0, 1000000, 0, 1000000) RETURNING id");
            long membership = one(st, "INSERT INTO memberships (tenant_id, membership_no, order_item_id, status, activated_at,"
                    + " valid_from, valid_until, max_participants_snapshot, activation_payment_ratio_snapshot,"
                    + " cancel_cutoff_minutes_snapshot, deduct_late_cancel_snapshot, deduct_no_show_snapshot) VALUES ("
                    + TENANT + ", '" + no + "', " + item + ", 'active', now() - interval '10 day',"
                    + " now() - interval '10 day', now() + interval '300 day', 1, 1, 0, false, false) RETURNING id");
            st.executeUpdate("INSERT INTO membership_participants (tenant_id, membership_id, customer_id, is_bearer,"
                    + " valid_from) VALUES (" + TENANT + ", " + membership + ", " + customer + ", false, now() - interval '10 day')");
        }
    }

    private void sql(String s) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            context(st);
            st.executeUpdate(s);
        }
    }

    private long soLong(String s) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement(); ResultSet rs = st.executeQuery(s)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private void cleanup() throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            for (String s : List.of(
                    "DELETE FROM pt_foc_grants WHERE tenant_id = " + TENANT,
                    "DELETE FROM booking_events WHERE tenant_id = " + TENANT,
                    "DELETE FROM usage_ledger WHERE tenant_id = " + TENANT,
                    "DELETE FROM bookings WHERE tenant_id = " + TENANT,
                    "DELETE FROM session_staff WHERE tenant_id = " + TENANT,
                    "DELETE FROM sessions WHERE tenant_id = " + TENANT,
                    "DELETE FROM membership_entitlements WHERE tenant_id = " + TENANT,
                    "DELETE FROM employee_job_roles WHERE tenant_id = " + TENANT,
                    "DELETE FROM job_roles WHERE tenant_id = " + TENANT)) {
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
