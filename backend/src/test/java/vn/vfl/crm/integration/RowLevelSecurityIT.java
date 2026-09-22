package vn.vfl.crm.integration;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import vn.vfl.crm.support.RequiresTestDatabase;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * BE-13 / T-series: row-level security, proved against the real runtime role.
 *
 * <p>BE-01 listed six RLS checks as <strong>blocked</strong> because no database existed with
 * the {@code crm_app} role, and the production instance connects as the {@code postgres}
 * superuser — which bypasses every policy, so testing there would have proved nothing. The
 * migrated test database now has {@code crm_app} as SECTION B defines it
 * ({@code NOSUPERUSER NOBYPASSRLS}), so these finally mean something.
 *
 * <p>Every statement here runs on a raw JDBC connection as {@code crm_app}, exactly as the
 * application does, with the tenant supplied through {@code crm.tenant_id} the way
 * {@code TenantContextAspect} sets it.
 */
@RequiresTestDatabase
@DisplayName("T-series: row-level security with the crm_app runtime role")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class RowLevelSecurityIT {

    private static final String APP_USER = "crm_app";
    private static final long TENANT_A = 901L;
    private static final long TENANT_B = 902L;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private vn.vfl.crm.support.TenantFixtures fixtures;

    @BeforeEach
    void prepare() throws Exception {
        fixtures.enableAppRoleLogin();
        fixtures.removeTenant(TENANT_A);
        fixtures.removeTenant(TENANT_B);
        fixtures.seedTenant(TENANT_A, "t901");
        fixtures.seedTenant(TENANT_B, "t902");
    }

    private Connection appConnection(Long tenantId) throws Exception {
        return fixtures.appConnection(tenantId);
    }

    private int countBranches(Connection c) throws Exception {
        return fixtures.countBranches(c);
    }

    // ═══════════════════════════════════════════════════════════════════

    @Test
    @Order(1)
    @DisplayName("the runtime role is not a superuser and cannot bypass RLS")
    void runtimeRoleCannotBypassRls() {
        Boolean superuser = jdbcTemplate.queryForObject(
                "SELECT rolsuper FROM pg_roles WHERE rolname = ?", Boolean.class, APP_USER);
        Boolean bypass = jdbcTemplate.queryForObject(
                "SELECT rolbypassrls FROM pg_roles WHERE rolname = ?", Boolean.class, APP_USER);

        // If either were true every policy below would pass vacuously.
        assertThat(superuser).isFalse();
        assertThat(bypass).isFalse();
    }

    @Test
    @Order(2)
    @DisplayName("RLS is enabled on the business tables")
    void rlsIsEnabled() {
        Integer enabled = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM pg_tables WHERE schemaname = 'public' AND rowsecurity",
                Integer.class);
        assertThat(enabled).isGreaterThan(50);

        // Các bảng do V6/V8 thêm nằm trong danh sách này có chủ đích: một bảng mới quên bật
        // RLS là một bảng đọc được xuyên tenant, và không có lỗi nào xuất hiện để ai phát hiện.
        for (String table : new String[]{"members", "memberships", "membership_change_requests",
                "access_visits", "usage_ledger", "customers",
                "promotions", "promotion_products", "promotion_branches", "contract_discounts",
                "voucher_campaigns", "vouchers", "voucher_campaign_products",
                "voucher_redemptions",
                "contract_addenda", "operation_requests"}) {
            Boolean on = jdbcTemplate.queryForObject(
                    "SELECT rowsecurity FROM pg_tables WHERE schemaname='public' AND tablename = ?",
                    Boolean.class, table);
            assertThat(on).as(table).isTrue();
        }
    }

    @Test
    @Order(3)
    @DisplayName("tenant A cannot see tenant B's rows")
    void tenantIsolation() throws Exception {
        try (Connection a = appConnection(901L)) {
            assertThat(countBranches(a))
                    .as("tenant 901 sees only its own two branches")
                    .isEqualTo(2);
            try (Statement st = a.createStatement();
                 ResultSet rs = st.executeQuery("SELECT DISTINCT tenant_id FROM branches")) {
                while (rs.next()) {
                    assertThat(rs.getLong(1)).isEqualTo(901L);
                }
            }
        }
        try (Connection b = appConnection(902L)) {
            assertThat(countBranches(b)).isEqualTo(2);
        }
    }

    @Test
    @Order(4)
    @DisplayName("without crm.tenant_id no rows are visible at all")
    void missingTenantContextYieldsNoRows() throws Exception {
        try (Connection none = appConnection(null)) {
            // Fail closed: a connection that forgot to set the tenant must not see everything.
            assertThat(countBranches(none)).isZero();
        }
    }

    @Test
    @Order(5)
    @DisplayName("a write aimed at another tenant does not land")
    void crossTenantWriteIsRefused() throws Exception {
        try (Connection a = appConnection(901L)) {
            try (Statement st = a.createStatement()) {
                // Updating tenant 902's branches while in tenant 901's context must affect
                // nothing — the rows are not even visible to this connection.
                int affected = st.executeUpdate(
                        "UPDATE branches SET name = 'HACKED' WHERE tenant_id = 902");
                assertThat(affected).isZero();
            }
        }
        Integer hacked = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM branches WHERE name = 'HACKED'", Integer.class);
        assertThat(hacked).isZero();
    }

    @Test
    @Order(6)
    @DisplayName("an INSERT carrying another tenant's id is rejected")
    void crossTenantInsertIsRejected() throws Exception {
        try (Connection a = appConnection(901L)) {
            assertThatThrownBy(() -> {
                try (Statement st = a.createStatement()) {
                    st.executeUpdate("INSERT INTO branches "
                            + "(tenant_id, code, name, timezone, is_active, created_at, updated_at) "
                            + "VALUES (902, 'SMUGGLED', 'Smuggled', 'Asia/Ho_Chi_Minh', true, now(), now())");
                }
            }).hasMessageContaining("policy");
        }
    }

    @Test
    @Order(7)
    @DisplayName("tenant context is per-connection, so pool reuse cannot leak it")
    void contextDoesNotLeakAcrossConnections() throws Exception {
        try (Connection a = appConnection(901L)) {
            assertThat(countBranches(a)).isEqualTo(2);
        }
        // A fresh connection from the same pool/driver starts with no tenant set. If the GUC
        // leaked, this would see tenant 901's rows.
        try (Connection fresh = appConnection(null)) {
            assertThat(countBranches(fresh)).isZero();
        }
    }

    @Test
    @Order(8)
    @DisplayName("set_config LOCAL does not survive the transaction that set it")
    void localContextEndsWithTheTransaction() throws Exception {
        try (Connection c = fixtures.appConnection(null)) {
            c.setAutoCommit(false);
            try (Statement st = c.createStatement()) {
                st.execute("SELECT set_config('crm.tenant_id', '901', true)"); // LOCAL
                assertThat(countBranches(c)).isEqualTo(2);
            }
            c.commit();
            // After the transaction the LOCAL setting is gone, so the next statement is
            // tenant-less and sees nothing. This is what makes REQUIRES_NEW safe.
            assertThat(countBranches(c)).isZero();
        }
    }

    @Test
    @Order(9)
    @DisplayName("the crm_* helper functions BE-10A probes for are present")
    void helperFunctionsExist() {
        for (String fn : new String[]{"crm_assert_request_applicable",
                "crm_record_free_activation_win", "crm_current_tenant_id", "crm_current_user_id"}) {
            Boolean present = jdbcTemplate.queryForObject("""
                    SELECT EXISTS (SELECT 1 FROM pg_proc p
                                     JOIN pg_namespace n ON n.oid = p.pronamespace
                                   WHERE n.nspname = 'public' AND p.proname = ?)
                    """, Boolean.class, fn);
            assertThat(present).as(fn).isTrue();
        }
    }

    @AfterEach
    void cleanup() throws Exception {
        fixtures.removeTenant(TENANT_A);
        fixtures.removeTenant(TENANT_B);
    }
}
