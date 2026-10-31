package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.sales.pricing.ContractPricing.ContractType;
import vn.vfl.crm.service.sales.pricing.PromotionEligibilityService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 31/10/2026 — màn lập hợp đồng chỉ hiện khuyến mãi ÁP ĐƯỢC cho sản phẩm đã chọn:
 * đang chạy, trong hạn, đúng loại hợp đồng, đúng CLB, và (nếu giới hạn sản phẩm) có sản phẩm trong phạm vi.
 */
@RequiresTestDatabase
@DisplayName("Khuyến mãi áp được cho hợp đồng đang soạn (31/10)")
class KhuyenMaiApDungIT {

    private static final long TENANT = 995L;

    @Autowired private TenantFixtures tenants;
    @Autowired private PromotionEligibilityService eligibility;

    private CustomerScopeFixtures world;
    private long b1;
    private long b2;
    private long spA;
    private long spB;
    private long kmChung;
    private long kmChoB;
    private long kmChiClb2;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        don();
        world.seedWorld(TENANT, "t995");
        b1 = world.branch1(TENANT);
        b2 = world.branch2(TENANT);
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.execute("SELECT set_config('crm.tenant_id', '" + TENANT + "', false)");
            spA = mot(st, "INSERT INTO products (tenant_id, code, name, product_type, revenue_category)"
                    + " VALUES (" + TENANT + ", 'A995', 'MBS A', 'membership', 'MBS') RETURNING id");
            spB = mot(st, "INSERT INTO products (tenant_id, code, name, product_type, revenue_category)"
                    + " VALUES (" + TENANT + ", 'B995', 'PT B', 'pt_package', 'PT') RETURNING id");
            kmChung = km(st, "CHUNG", "current_date - 1", "current_date + 30", true, true);
            kmChoB = km(st, "CHO-B", "current_date - 1", "current_date + 30", true, true);
            st.executeUpdate("INSERT INTO promotion_products (tenant_id, promotion_id, product_id) VALUES ("
                    + TENANT + ", " + kmChoB + ", " + spB + ")");
            kmChiClb2 = km(st, "CLB2", "current_date - 1", "current_date + 30", true, true);
            st.executeUpdate("INSERT INTO promotion_branches (tenant_id, promotion_id, branch_id) VALUES ("
                    + TENANT + ", " + kmChiClb2 + ", " + b2 + ")");
            km(st, "HET-HAN", "current_date - 30", "current_date - 1", true, true);
            km(st, "SAP-TOI", "current_date + 2", "current_date + 30", true, true);
            km(st, "CHI-TAI-TUC", "current_date - 1", "current_date + 30", false, true);
        }
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        don();
    }

    @Test
    @DisplayName("Lọc theo sản phẩm, CLB, loại hợp đồng và hạn; chưa chọn sản phẩm thì rỗng")
    void locDungChuongTrinh() {
        TenantUserPrincipal p = world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
        OffsetDateTime luc = OffsetDateTime.now();
        assertThat(eligibility.dsApDung(TENANT, b1, ContractType.NEW, Set.of(spA), luc))
                .containsExactly(kmChung);
        assertThat(eligibility.dsApDung(TENANT, b1, ContractType.NEW, Set.of(spA, spB), luc))
                .containsExactly(kmChung, kmChoB);
        assertThat(eligibility.dsApDung(TENANT, b2, ContractType.NEW, Set.of(spA), luc))
                .containsExactly(kmChung, kmChiClb2);
        assertThat(eligibility.dsApDung(TENANT, b1, ContractType.RENEW, Set.of(spA), luc))
                .hasSize(2); // CHUNG + CHI-TAI-TUC
        assertThat(eligibility.dsApDung(TENANT, b1, ContractType.NEW, Set.of(), luc)).isEmpty();
    }

    private long km(Statement st, String ma, String tu, String den, boolean moi, boolean taiTuc) throws SQLException {
        return mot(st, "INSERT INTO promotions (tenant_id, code, name, discount_kind, discount_value, starts_on, ends_on,"
                + " applies_new, applies_renew) VALUES (" + TENANT + ", '" + ma + "', 'KM " + ma + "', 'percent', 10, "
                + tu + ", " + den + ", " + moi + ", " + taiTuc + ") RETURNING id");
    }

    private void don() throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            for (String s : List.of(
                    "DELETE FROM promotion_products WHERE tenant_id = " + TENANT,
                    "DELETE FROM promotion_branches WHERE tenant_id = " + TENANT,
                    "DELETE FROM promotions WHERE tenant_id = " + TENANT)) {
                try {
                    st.executeUpdate(s);
                } catch (SQLException ignored) {
                    // Bảng không có ở schema này.
                }
            }
        }
        world.removeWorld(TENANT);
    }

    private static long mot(Statement st, String s) throws SQLException {
        try (ResultSet rs = st.executeQuery(s)) {
            rs.next();
            return rs.getLong(1);
        }
    }
}
