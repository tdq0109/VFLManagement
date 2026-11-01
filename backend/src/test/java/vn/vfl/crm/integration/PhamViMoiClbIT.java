package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.auth.AuthService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * V53 — "Làm việc ở mọi CLB": cờ của vai trò (app_roles.all_branches) và ngoại lệ của nhân viên
 * (employees.all_branches_override) mở rộng phạm vi lúc dựng phiên, không cần dòng user_branch_roles ở mọi CLB.
 */
@RequiresTestDatabase
@DisplayName("Làm việc ở mọi CLB: cờ vai trò + ngoại lệ nhân viên, tính lúc đăng nhập")
class PhamViMoiClbIT {

    private static final long TENANT = 987L;
    private static final String MAT_KHAU = "MatKhau987";

    @Autowired private TenantFixtures tenants;
    @Autowired private AuthService auth;
    @Autowired private PermissionEvaluator quyen;
    @Autowired private PasswordEncoder encoder;

    private CustomerScopeFixtures world;
    private long b1;
    private long b2;
    private String login;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        world.removeWorld(TENANT);
        world.seedWorld(TENANT, "t987");
        b1 = world.branch1(TENANT);
        b2 = world.branch2(TENANT);
        long uid = world.userId(TENANT, CustomerScopeFixtures.ROLE_STAFF);
        long rid = world.roleId(TENANT, CustomerScopeFixtures.ROLE_STAFF);
        login = "staff-" + TENANT;
        // STAFF chỉ được gán ở CLB 1 (cấp CLB, không cấp công ty) — như một Sale gán tại CLB nhà.
        sql("DELETE FROM tenant_user_roles WHERE tenant_id = " + TENANT + " AND user_id = " + uid,
            "INSERT INTO user_branch_roles (tenant_id, user_id, branch_id, role_id) VALUES ("
                    + TENANT + ", " + uid + ", " + b1 + ", " + rid + ")",
            "UPDATE users SET password_hash = '" + encoder.encode(MAT_KHAU) + "' WHERE id = " + uid);
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        world.removeWorld(TENANT);
    }

    @Test
    @DisplayName("vai trò chưa bật: chỉ CLB đã gán, không thao tác được cấp công ty")
    void chuaBat() {
        TenantUserPrincipal p = dangNhap();
        assertThat(p.isMoiClb()).isFalse();
        assertThat(p.getBranchRoles()).containsOnlyKeys(b1);
        assertThat(quyen.hasPermission(p, "CUSTOMER_LOOKUP", b1)).isTrue();
        assertThat(quyen.hasPermission(p, "CUSTOMER_LOOKUP", b2)).isFalse();
        assertThat(quyen.hasPermission(p, "CUSTOMER_LOOKUP", null)).isFalse();
    }

    @Test
    @DisplayName("bật cờ cho vai trò: có vai trò ở mọi CLB và ở \"Tất cả CLB\"; ngoại lệ tắt thì về CLB đã gán")
    void batTheoVaiTroVaNgoaiLe() throws Exception {
        sql("UPDATE app_roles SET all_branches = true WHERE id = " + world.roleId(TENANT, CustomerScopeFixtures.ROLE_STAFF));
        TenantUserPrincipal p = dangNhap();
        assertThat(p.isMoiClb()).isTrue();
        assertThat(p.getBranchRoles()).containsKeys(b1, b2);
        assertThat(quyen.hasPermission(p, "CUSTOMER_LOOKUP", b2)).isTrue();
        assertThat(quyen.hasPermission(p, "CUSTOMER_LOOKUP", null)).isTrue();
        // Quyền vai trò không có thì vẫn không có — cờ chỉ mở rộng PHẠM VI, không thêm quyền.
        assertThat(quyen.hasPermission(p, "CUSTOMER_READ", b2)).isFalse();

        sql("UPDATE employees SET all_branches_override = false WHERE id = "
                + world.employeeId(TENANT, CustomerScopeFixtures.ROLE_STAFF));
        TenantUserPrincipal tat = dangNhap();
        assertThat(tat.isMoiClb()).isFalse();
        assertThat(tat.getBranchRoles()).containsOnlyKeys(b1);
    }

    @Test
    @DisplayName("ngoại lệ bật cho một người dù vai trò chưa bật")
    void ngoaiLeBat() throws Exception {
        sql("UPDATE employees SET all_branches_override = true WHERE id = "
                + world.employeeId(TENANT, CustomerScopeFixtures.ROLE_STAFF));
        TenantUserPrincipal p = dangNhap();
        assertThat(p.isMoiClb()).isTrue();
        assertThat(p.getBranchRoles()).containsKeys(b1, b2);
    }

    private TenantUserPrincipal dangNhap() {
        return auth.xacThucTaiCho(TENANT, login, MAT_KHAU).orElseThrow();
    }

    private void sql(String... lenh) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            for (String l : lenh) st.executeUpdate(l);
        }
    }
}
