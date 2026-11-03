package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import vn.vfl.crm.dto.admin.TaiKhoanViews;
import vn.vfl.crm.security.JwtTokenProvider;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.admin.TaiKhoanService;
import vn.vfl.crm.service.auth.AuthService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V55 — quyền riêng từng tài khoản (màn Tài khoản): cộng thêm ngoài vai trò, áp ở mọi CLB tài khoản làm việc, có
 * trong phiên từ lần đăng nhập kế tiếp. LEAD_VIEW_ALL là quyền điển hình được cấp kiểu này.
 */
@RequiresTestDatabase
@DisplayName("Quyền riêng từng tài khoản: cấp ở màn Tài khoản, áp lúc đăng nhập")
class QuyenRiengTaiKhoanIT {

    private static final long TENANT = 985L;
    private static final String MAT_KHAU = "MatKhau985";

    @Autowired private TenantFixtures tenants;
    @Autowired private AuthService auth;
    @Autowired private TaiKhoanService taiKhoan;
    @Autowired private PermissionEvaluator quyen;
    @Autowired private PasswordEncoder encoder;
    @Autowired private JwtTokenProvider jwt;

    private CustomerScopeFixtures world;
    private long b1;
    private long b2;
    private long staffId;
    private String login;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        world.removeWorld(TENANT);
        world.seedWorld(TENANT, "t985");
        world.grantAllPermissions(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        b1 = world.branch1(TENANT);
        b2 = world.branch2(TENANT);
        staffId = world.userId(TENANT, CustomerScopeFixtures.ROLE_STAFF);
        long rid = world.roleId(TENANT, CustomerScopeFixtures.ROLE_STAFF);
        login = "staff-" + TENANT;
        sql("DELETE FROM tenant_user_roles WHERE tenant_id = " + TENANT + " AND user_id = " + staffId,
            "INSERT INTO user_branch_roles (tenant_id, user_id, branch_id, role_id) VALUES ("
                    + TENANT + ", " + staffId + ", " + b1 + ", " + rid + ")",
            "UPDATE users SET password_hash = '" + encoder.encode(MAT_KHAU) + "' WHERE id = " + staffId);
        TenantUserPrincipal admin = world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(admin, null, admin.getAuthorities()));
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        world.removeWorld(TENANT);
    }

    @Test
    @DisplayName("cấp LEAD_VIEW_ALL cho riêng một tài khoản: có ở CLB làm việc và \"Tất cả CLB\", không mở CLB khác")
    void capVaGo() throws Exception {
        TenantUserPrincipal truoc = dangNhap();
        assertThat(quyen.hasPermission(truoc, "LEAD_VIEW_ALL", b1)).isFalse();

        TaiKhoanViews.QuyenRieng sau = taiKhoan.doiQuyenRieng(staffId,
                new TaiKhoanViews.DoiQuyenRieng(List.of("LEAD_VIEW_ALL", " LEAD_VIEW_ALL ")));
        assertThat(sau.daCap()).containsExactly("LEAD_VIEW_ALL");
        assertThat(sau.khaDung()).anySatisfy(q -> assertThat(q.ma()).isEqualTo("LEAD_SOURCE_MANAGE"));
        assertThat(so("SELECT count(*) FROM audit_logs WHERE tenant_id = " + TENANT
                + " AND action = 'ASSIGN_PERMISSIONS' AND entity_id = " + staffId)).isEqualTo(1);

        TenantUserPrincipal p = dangNhap();
        assertThat(p.getQuyenRieng()).containsExactly("LEAD_VIEW_ALL");
        assertThat(p.getPermissions()).contains("LEAD_VIEW_ALL");
        assertThat(p.getAuthorities()).extracting(GrantedAuthority::getAuthority).contains("LEAD_VIEW_ALL");
        assertThat(quyen.hasPermission(p, "LEAD_VIEW_ALL", b1)).isTrue();
        assertThat(quyen.hasPermission(p, "LEAD_VIEW_ALL", null)).isTrue();
        assertThat(quyen.hasPermission(p, "LEAD_VIEW_ALL", b2)).isFalse();
        assertThat(quyen.resolveBranchPermissions(p).get(String.valueOf(b1))).contains("LEAD_VIEW_ALL");

        // Phiên đi qua JWT vẫn mang quyền riêng.
        var claims = jwt.parseToken(jwt.generateAccessToken(p, null));
        assertThat(claims.get("quyenRieng", List.class)).containsExactly("LEAD_VIEW_ALL");

        taiKhoan.doiQuyenRieng(staffId, new TaiKhoanViews.DoiQuyenRieng(List.of()));
        TenantUserPrincipal go = dangNhap();
        assertThat(go.getQuyenRieng()).isEmpty();
        assertThat(quyen.hasPermission(go, "LEAD_VIEW_ALL", b1)).isFalse();
    }

    @Test
    @DisplayName("mã không tồn tại bị từ chối, không tự cấp cho mình")
    void tuChoi() {
        assertThatThrownBy(() -> taiKhoan.doiQuyenRieng(staffId,
                new TaiKhoanViews.DoiQuyenRieng(List.of("KHONG_CO_MA_NAY"))))
                .isInstanceOf(RuntimeException.class);
        long adminId = world.userId(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        assertThatThrownBy(() -> taiKhoan.doiQuyenRieng(adminId,
                new TaiKhoanViews.DoiQuyenRieng(List.of("LEAD_VIEW_ALL"))))
                .isInstanceOf(RuntimeException.class);
    }

    private TenantUserPrincipal dangNhap() {
        return auth.xacThucTaiCho(TENANT, login, MAT_KHAU).orElseThrow();
    }

    private void sql(String... lenh) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            for (String l : lenh) st.executeUpdate(l);
        }
    }

    private long so(String q) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement(); ResultSet rs = st.executeQuery(q)) {
            rs.next();
            return rs.getLong(1);
        }
    }
}
