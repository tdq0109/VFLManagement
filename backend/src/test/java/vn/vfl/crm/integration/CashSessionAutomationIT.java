package vn.vfl.crm.integration;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.vfl.crm.dto.baocao.TongQuanViews;
import vn.vfl.crm.dto.pos.PosViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.baocao.TongQuanService;
import vn.vfl.crm.service.pos.CaThuNganService;
import vn.vfl.crm.service.pos.CashSessionAutomation;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V73: automatic cash sessions on the real schema — the job closes a session left open from an earlier day,
 * saves day closings waiting for review, opens today's session, closes it at the closing hour and saves the
 * previous month's summary. The scheduler is off in tests; the pass is run with a simulated clock and without
 * a SecurityContext, like the scheduler thread.
 */
@RequiresTestDatabase
@TestPropertySource(properties = {"crm.jobs.cash-session.open-time=06:00", "crm.jobs.cash-session.close-time=22:00"})
@DisplayName("Ca thu ngân tự động: mở 06:00, đóng 22:00, tự chốt ngày chờ duyệt, tổng hợp tháng")
class CashSessionAutomationIT {

    private static final long TENANT = 974L;
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired private TenantFixtures tenants;
    @Autowired private CashSessionAutomation automation;
    @Autowired private CaThuNganService cashier;
    @Autowired private TongQuanService overview;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private EntityManager em;

    private CustomerScopeFixtures world;
    private long userId;
    private long b1;
    private LocalDate today;
    private LocalDate staleDay;
    private long staleSession;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        world.removeWorld(TENANT);
        world.seedWorld(TENANT, "t974");
        world.grantAllPermissions(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        userId = world.userId(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        b1 = world.branch1(TENANT);
        today = LocalDate.now(VN);
        staleDay = today.minusDays(2);
        SecurityContextHolder.clearContext();
        seed();
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        world.removeWorld(TENANT);
    }

    @Test
    @DisplayName("ca bỏ quên từ ngày trước: tự đóng, tự chốt ngày đó; tiền hôm nay vào ca hôm nay")
    void staleSessionIsClosedAndTodayGetsItsOwnSession() throws Exception {
        pass(at(today, "10:00"));

        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            assertThat(text(st, "SELECT status || '/' || auto_closed || '/' || counted_cash::bigint || '/' || expected_cash::bigint"
                    + " FROM cash_sessions WHERE id = " + staleSession))
                    .as("closed by the system, counted = expected = 100k opening + 300k cash")
                    .isEqualTo("closed/true/400000/400000");
            assertThat(text(st, "SELECT is_auto || '/' || (closed_by IS NULL) || '/' || (reviewed_at IS NULL) || '/' || cash_total::bigint"
                    + " FROM cash_day_closings WHERE tenant_id = " + TENANT + " AND business_date = DATE '" + staleDay + "'"))
                    .isEqualTo("true/true/true/300000");
            assertThat(text(st, "SELECT business_date || '/' || auto_opened || '/' || (cashier_user_id IS NULL) || '/' || opening_cash::bigint"
                    + " FROM cash_sessions WHERE tenant_id = " + TENANT + " AND status = 'open'"))
                    .as("today's automatic session carries the cash left in the register")
                    .isEqualTo(today + "/true/true/400000");
        }

        // Money collected today lands on today in the Overview.
        long todaySession;
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            context(st);
            todaySession = one(st, "SELECT id FROM cash_sessions WHERE tenant_id = " + TENANT + " AND status = 'open'");
            payment(st, order, 250_000, "TIMESTAMPTZ '" + today + " 10:30:00+07'", todaySession);
        }
        login(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        TongQuanViews.Tien money = overview.xem(today.toString(), today.toString(), String.valueOf(b1)).tien();
        assertThat(money.homNay().thu()).isEqualTo(250_000);
        assertThat(money.caHomNay().dangMo()).isEqualTo(1);
        PosViews.CaThuNgan open = cashier.caDangMo(String.valueOf(b1));
        assertThat(open.thuNganTen()).isEqualTo("Ca tự động");
        assertThat(open.cuaToi()).as("anyone working shifts at the club works in the automatic session").isTrue();
        assertThat(open.automatic()).isTrue();
    }

    @Test
    @DisplayName("22:00: tự đóng ca hôm nay và tự chốt ngày; sau đó không mở lại ca trong ngày")
    void closingHourClosesTodayAndDoesNotReopen() throws Exception {
        pass(at(today, "10:00"));
        pass(at(today, "22:05"));
        pass(at(today, "22:10"));
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            assertThat(one(st, "SELECT count(*) FROM cash_sessions WHERE tenant_id = " + TENANT + " AND status = 'open'")).isZero();
            assertThat(one(st, "SELECT count(*) FROM cash_sessions WHERE tenant_id = " + TENANT
                    + " AND business_date = DATE '" + today + "'")).isEqualTo(1);
            assertThat(text(st, "SELECT is_auto::text FROM cash_day_closings WHERE tenant_id = " + TENANT
                    + " AND business_date = DATE '" + today + "'")).isEqualTo("true");
        }
    }

    @Test
    @DisplayName("ngày tự chốt: phải đối soát ca rồi mới duyệt được; người thu không phải là người duyệt")
    void reviewNeedsReconciledSessions() throws Exception {
        pass(at(today, "10:00"));
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("INSERT INTO app_role_permissions (tenant_id, role_id, permission_id) SELECT " + TENANT
                    + ", " + world.roleId(TENANT, CustomerScopeFixtures.ROLE_ACCOUNTANT)
                    + ", p.id FROM permissions p WHERE p.code = 'SHIFT_RECONCILE' ON CONFLICT DO NOTHING");
        }
        String closingId;
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            closingId = String.valueOf(one(st, "SELECT id FROM cash_day_closings WHERE tenant_id = " + TENANT
                    + " AND business_date = DATE '" + staleDay + "'"));
        }
        login(world.principal(TENANT, CustomerScopeFixtures.ROLE_ACCOUNTANT, b1));
        assertThatThrownBy(() -> cashier.reviewDayClosing(closingId, new PosViews.ReviewDayClosing(null)))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getCode()).isEqualTo("SHIFT_NOT_RECONCILED"));

        cashier.doiSoatCa(String.valueOf(staleSession), new PosViews.DoiSoatCa(null));
        PosViews.ChotNgay reviewed = cashier.reviewDayClosing(closingId, new PosViews.ReviewDayClosing("Đã đếm két"));
        assertThat(reviewed.automatic()).isTrue();
        assertThat(reviewed.reviewedAt()).isNotNull();
        assertThat(reviewed.reviewNote()).isEqualTo("Đã đếm két");
        assertThat(reviewed.nguoiChotTen()).isEqualTo("Hệ thống");
    }

    @Test
    @DisplayName("ngày 1: lưu tổng hợp tháng trước một lần, theo ngày thu giờ CLB")
    void monthSummaryIsSavedOnce() throws Exception {
        LocalDate lastMonth = today.withDayOfMonth(1).minusMonths(1);
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            context(st);
            payment(st, order, 700_000, "TIMESTAMPTZ '" + lastMonth.plusDays(4) + " 09:00:00+07'", null);
        }
        pass(at(today, "10:00"));
        pass(at(today, "11:00"));
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            assertThat(one(st, "SELECT count(*) FROM cash_month_summaries WHERE tenant_id = " + TENANT)).isEqualTo(1);
            assertThat(one(st, "SELECT transfer_in::bigint FROM cash_month_summaries WHERE tenant_id = " + TENANT
                    + " AND month_start = DATE '" + lastMonth + "'")).isEqualTo(700_000);
        }
        login(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        PosViews.MonthSummary s = cashier.monthSummary(String.valueOf(b1), lastMonth.toString().substring(0, 7));
        assertThat(s.transferIn()).isEqualTo(700_000);
        assertThat(s.net()).isEqualTo(700_000);
    }

    // ═══════════════════════════════ Helpers ═══════════════════════════════

    private long order;

    private void seed() throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            context(st);
            order = one(st, "INSERT INTO orders (tenant_id, order_no, branch_id, customer_id, channel, status, currency,"
                    + " created_by) VALUES (" + TENANT + ", 'ORD-CA-974', " + b1 + ", " + world.customerAtB1(TENANT)
                    + ", 'contract', 'confirmed', 'VND', " + userId + ") RETURNING id");
            // A session opened by hand two days ago and never closed.
            staleSession = one(st, "INSERT INTO cash_sessions (tenant_id, branch_id, session_code, business_date,"
                    + " cashier_user_id, status, opened_at, opening_cash) VALUES (" + TENANT + ", " + b1
                    + ", 'CA-974-STALE', DATE '" + staleDay + "', " + userId + ", 'open', TIMESTAMPTZ '" + staleDay
                    + " 08:00:00+07', 100000) RETURNING id");
            payment(st, order, 300_000, "TIMESTAMPTZ '" + staleDay + " 09:00:00+07'", staleSession);
        }
    }

    /** One pass of the job for the club, on the scheduler's terms: no SecurityContext, tenant set by hand. */
    private void pass(Instant now) {
        SecurityContextHolder.clearContext();
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            em.createNativeQuery("SELECT set_config('crm.tenant_id', :t, true)")
                    .setParameter("t", String.valueOf(TENANT)).getSingleResult();
            automation.runForBranch(TENANT, b1, now);
        });
    }

    private static Instant at(LocalDate day, String time) {
        return day.atTime(java.time.LocalTime.parse(time)).atZone(VN).toInstant();
    }

    private void payment(Statement st, long orderId, long amount, String paidAt, Long session) throws SQLException {
        String key = "CA974-" + System.nanoTime();
        String method = session == null ? "bank_transfer" : "cash";
        st.executeUpdate("INSERT INTO payments (tenant_id, receipt_no, order_id, direction, method, amount, status,"
                + " paid_at, received_by, idempotency_key, confirmed_at, confirmed_by, cash_session_id) VALUES ("
                + TENANT + ", '" + key + "', " + orderId + ", 'receipt', '" + method + "', " + amount + ", 'confirmed', "
                + paidAt + ", " + userId + ", '" + key + "', " + paidAt + ", " + userId + ", " + session + ")");
    }

    private void login(TenantUserPrincipal p) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }

    private void context(Statement st) throws SQLException {
        st.execute("SELECT set_config('crm.tenant_id', '" + TENANT + "', false)");
        st.execute("SELECT set_config('crm.user_id', '" + userId + "', false)");
    }

    private static long one(Statement st, String sql) throws SQLException {
        try (ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private static String text(Statement st, String sql) throws SQLException {
        try (ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }
}
