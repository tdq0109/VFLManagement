package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.membership.BulkExtensionViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.service.membership.BulkExtensionService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@RequiresTestDatabase
@DisplayName("Bulk extension (bug log #40)")
class BulkExtensionIT {

    private static final long T = 983L;

    @Autowired private TenantFixtures tenants;
    @Autowired private BulkExtensionService service;

    private CustomerScopeFixtures world;
    private long b1;
    private long b2;
    private long customer;
    private long admin;
    private int seq;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        clean();
        world.seedWorld(T, "t983");
        b1 = world.branch1(T);
        b2 = world.branch2(T);
        customer = world.customerAtB1(T);
        admin = world.userId(T, CustomerScopeFixtures.ROLE_ADMIN);
        as(CustomerScopeFixtures.ROLE_ADMIN);
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        clean();
    }

    @Test
    @DisplayName("extends running packages of the chosen kind and club only, and revert takes the days back")
    void extendsAndReverts() throws Exception {
        long mbsActive = pkg("membership", "active", b1, 30);
        long ptFrozen = pkg("pt_package", "frozen", b1, 20);
        long mbsOtherClub = pkg("membership", "active", b2, 30);
        long mbsExpired = pkg("membership", "expired", b1, -5);
        long classPack = pkg("class_pack", "active", b1, 30);
        long expiredBefore = daysLeft(mbsExpired);

        var input = new BulkExtensionViews.Input("all", List.of(String.valueOf(b1)), 7, "Nghỉ Tết");
        var preview = service.preview(input);
        assertThat(preview.membershipCount()).isEqualTo(1);
        assertThat(preview.ptPackageCount()).isEqualTo(1);

        var done = service.run(input);
        assertThat(done.affectedCount()).isEqualTo(2);
        assertThat(done.status()).isEqualTo("applied");
        assertThat(done.branchIds()).containsExactly(String.valueOf(b1));
        assertThat(daysLeft(mbsActive)).isEqualTo(37);
        assertThat(daysLeft(ptFrozen)).isEqualTo(27);
        assertThat(daysLeft(mbsOtherClub)).isEqualTo(30);
        assertThat(daysLeft(mbsExpired)).isEqualTo(expiredBefore);
        assertThat(daysLeft(classPack)).isEqualTo(30);
        assertThat(sql("SELECT count(*) FROM membership_changes WHERE change_type = 'extension' AND bonus_days = 7"
                + " AND tenant_id = " + T)).isEqualTo(2);

        // a package that has since been cancelled keeps its date on revert
        sql("UPDATE memberships SET status = 'cancelled' WHERE id = " + ptFrozen + " RETURNING id");
        var reverted = service.revert(done.id(), new BulkExtensionViews.RevertInput("Chạy nhầm"));
        assertThat(reverted.status()).isEqualTo("reverted");
        assertThat(reverted.revertedCount()).isEqualTo(1);
        assertThat(daysLeft(mbsActive)).isEqualTo(30);
        assertThat(daysLeft(ptFrozen)).isEqualTo(27);

        assertThatThrownBy(() -> service.revert(done.id(), new BulkExtensionViews.RevertInput("Lần nữa")))
                .isInstanceOf(ProblemException.class).hasMessageContaining("đã được huỷ");
        assertThat(service.list(1, 20).total()).isEqualTo(1);
    }

    @Test
    @DisplayName("membership kind over every club skips PT packages; nothing matching is refused")
    void filtersByKindAndRefusesEmpty() throws Exception {
        long mbs = pkg("membership", "active", b2, 10);
        long pt = pkg("pt_package", "active", b2, 10);

        var done = service.run(new BulkExtensionViews.Input("membership", List.of(), 3, "Sửa CLB"));
        assertThat(done.affectedCount()).isEqualTo(1);
        assertThat(done.branchIds()).isEmpty();
        assertThat(daysLeft(mbs)).isEqualTo(13);
        assertThat(daysLeft(pt)).isEqualTo(10);

        assertThatThrownBy(() -> service.run(new BulkExtensionViews.Input("pt_package", List.of(String.valueOf(b1)),
                3, "Sửa CLB"))).isInstanceOf(ProblemException.class).hasMessageContaining("Không có gói");
        assertThatThrownBy(() -> service.run(new BulkExtensionViews.Input("all", List.of(), 0, "x")))
                .isInstanceOf(ProblemException.class).hasMessageContaining("Số ngày");
        assertThatThrownBy(() -> service.run(new BulkExtensionViews.Input("all", List.of(), 3, " ")))
                .isInstanceOf(ProblemException.class).hasMessageContaining("lý do");
    }

    @Test
    @DisplayName("only an admin may run it")
    void adminOnly() {
        as(CustomerScopeFixtures.ROLE_LEADER);
        assertThatThrownBy(() -> service.run(new BulkExtensionViews.Input("all", List.of(), 3, "Tết")))
                .isInstanceOf(AccessDeniedException.class);
    }

    // ── data ─────────────────────────────────────────────

    /** A package sold at {@code branch}, ending {@code endsIn} days from now. */
    private long pkg(String productType, String status, long branch, int endsIn) throws Exception {
        int n = ++seq;
        String code = "BE983-" + n;
        long product = sql("INSERT INTO products (tenant_id, code, name, product_type, revenue_category) VALUES (" + T
                + ", '" + code + "', 'Goi " + n + "', '" + productType + "', " + (productType.equals("pt_package") ? "'PT'" : "'MBS'") + ") RETURNING id");
        long version = sql("INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from,"
                + " list_price_gross, tax_rate, duration_months, duration_days) VALUES (" + T + ", " + product
                + ", 1, now() - interval '400 day', 1000000, 0, 6, 0) RETURNING id");
        long order = sql("INSERT INTO orders (tenant_id, order_no, branch_id, customer_id, channel, status, currency,"
                + " created_by) VALUES (" + T + ", '" + code + "', " + branch + ", " + customer
                + ", 'pos', 'confirmed', 'VND', " + admin + ") RETURNING id");
        long line = sql("INSERT INTO order_items (tenant_id, order_id, line_no, product_version_id,"
                + " description_snapshot, quantity, unit_price_gross, discount_rate, discount_amount, tax_rate,"
                + " gross_amount, tax_amount, net_amount) VALUES (" + T + ", " + order + ", 1, " + version
                + ", 'Goi', 1, 1000000, 0, 0, 0, 1000000, 0, 1000000) RETURNING id");
        String from = "date_trunc('day', now()) - interval '100 day'";
        String until = "date_trunc('day', now()) + interval '" + endsIn + " day' + interval '12 hour'";
        return sql("INSERT INTO memberships (tenant_id, membership_no, order_item_id, status, activated_at,"
                + " valid_from, valid_until, max_participants_snapshot, activation_payment_ratio_snapshot,"
                + " cancel_cutoff_minutes_snapshot, deduct_late_cancel_snapshot, deduct_no_show_snapshot) VALUES ("
                + T + ", '" + code + "', " + line + ", '" + status + "', " + from + ", " + from + ", " + until
                + ", 1, 1, 0, false, false) RETURNING id");
    }

    private long daysLeft(long membership) throws Exception {
        return sql("SELECT extract(day from valid_until - date_trunc('day', now()))::bigint FROM memberships"
                + " WHERE id = " + membership);
    }

    private void as(int role) {
        var p = world.principal(T, role, b1, b2);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }

    private long sql(String sql) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.execute("SELECT set_config('crm.tenant_id', '" + T + "', false)");
            st.execute("SELECT set_config('crm.user_id', '" + admin + "', false)");
            try (ResultSet rs = st.executeQuery(sql)) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private void clean() throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.execute("SET session_replication_role = replica");
            for (String table : List.of("audit_logs", "bulk_extension_items", "bulk_extensions", "membership_changes",
                    "memberships", "order_items", "orders", "product_versions", "products")) {
                st.executeUpdate("DELETE FROM " + table + " WHERE tenant_id = " + T);
            }
        }
        if (world != null) world.removeWorld(T);
    }
}
