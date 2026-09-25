package vn.vfl.crm.support;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

/**
 * Seeds tenants and branches for integration tests (BE-13).
 *
 * <p>Uses a <strong>superuser</strong> connection on purpose. SECTION B sets
 * {@code FORCE ROW LEVEL SECURITY}, so even the schema owner is subject to the tenant
 * policies, and {@code tenants} has INSERT revoked from {@code crm_app} outright — a tenant is
 * provisioned out-of-band by an administrator, not by the application. Seeding this way mirrors
 * how a tenant really comes into existence.
 *
 * <p>It also grants {@code crm_app} a login so tests can connect AS the runtime role. Its
 * {@code NOSUPERUSER}/{@code NOBYPASSRLS} attributes are left exactly as SECTION B set them —
 * without those, every RLS assertion would pass vacuously.
 */
@Component
public class TenantFixtures {

    @Value("${crm.test.admin.url}")
    private String adminUrl;
    @Value("${crm.test.admin.username}")
    private String adminUsername;
    @Value("${crm.test.admin.password}")
    private String adminPassword;
    @Value("${crm.test.app-role.username}")
    private String appUsername;
    @Value("${crm.test.app-role.password}")
    private String appPassword;

    public Connection adminConnection() throws Exception {
        return DriverManager.getConnection(adminUrl, adminUsername, adminPassword);
    }

    /** A connection as the runtime role, with the tenant GUC set the way the app sets it. */
    public Connection appConnection(Long tenantId) throws Exception {
        Connection c = DriverManager.getConnection(adminUrl, appUsername, appPassword);
        if (tenantId != null) {
            try (Statement st = c.createStatement()) {
                st.execute("SELECT set_config('crm.tenant_id', '" + tenantId + "', false)");
            }
        }
        return c;
    }

    /** Give crm_app a login without touching its NOSUPERUSER / NOBYPASSRLS attributes. */
    public void enableAppRoleLogin() throws Exception {
        try (Connection c = adminConnection(); Statement st = c.createStatement()) {
            st.execute("ALTER ROLE " + appUsername + " LOGIN PASSWORD '" + appPassword + "'");
        }
    }

    /**
     * Create a tenant with two branches.
     *
     * <p>{@code status} must be {@code active}: the {@code tenant_isolation} policy requires it,
     * so a suspended tenant's rows are invisible even with the right GUC.
     */
    /* tenants.code lưu IN HOA (ck_tenants_code, V23 — luật đang chạy trên Supabase); mã CLB vẫn
       dựng từ `code` như cũ. */
    public void seedTenant(long tenantId, String code) throws Exception {
        try (Connection c = adminConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("INSERT INTO tenants (id, code, name, status, timezone, currency) VALUES ("
                    + tenantId + ", '" + code.toUpperCase() + "', 'Tenant " + tenantId
                    + "', 'active', 'Asia/Ho_Chi_Minh', 'VND') ON CONFLICT (id) DO NOTHING");
            for (int b = 1; b <= 2; b++) {
                st.executeUpdate("INSERT INTO branches (tenant_id, code, name, timezone, is_active) VALUES ("
                        + tenantId + ", '" + code + "-b" + b + "', 'Branch " + b
                        + "', 'Asia/Ho_Chi_Minh', true) ON CONFLICT DO NOTHING");
            }
        }
    }

    public void removeTenant(long tenantId) throws Exception {
        try (Connection c = adminConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("DELETE FROM branches WHERE tenant_id = " + tenantId);
            st.executeUpdate("DELETE FROM tenants WHERE id = " + tenantId);
        }
    }

    /** Run a scalar count on the given connection, honouring whatever tenant it is set to. */
    public int countRows(Connection c, String sql) throws Exception {
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getInt(1);
        }
    }

    public int countBranches(Connection c) throws Exception {
        try (Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT count(*) FROM branches")) {
            rs.next();
            return rs.getInt(1);
        }
    }
}
