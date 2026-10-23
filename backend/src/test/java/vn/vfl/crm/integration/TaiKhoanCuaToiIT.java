package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import vn.vfl.crm.dto.admin.TaiKhoanViews;
import vn.vfl.crm.dto.auth.LoginRequest;
import vn.vfl.crm.dto.auth.TaiKhoanCuaToiViews;
import vn.vfl.crm.dto.auth.TokenResponse;
import vn.vfl.crm.exception.TokenRefreshException;
import vn.vfl.crm.security.JwtTokenProvider;
import vn.vfl.crm.service.admin.TaiKhoanService;
import vn.vfl.crm.service.auth.AuthService;
import vn.vfl.crm.service.auth.PhienDangNhap;
import vn.vfl.crm.service.auth.TaiKhoanCuaToiService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * "Tài khoản của tôi" và thu hồi phiên trên DB + Redis thật.
 *
 * <p>Hai thiết bị cùng đăng nhập. Thiết bị A tự đổi mật khẩu → A dùng tiếp, B bị thu hồi (refresh
 * bị từ chối, access token bị bộ lọc JWT coi là đã thu hồi). Quản trị đặt lại mật khẩu → cả A cũng
 * bị thu hồi.
 */
@RequiresTestDatabase
@DisplayName("Tài khoản của tôi: đổi mật khẩu và thu hồi phiên")
class TaiKhoanCuaToiIT {

    private static final long TENANT = 961L;

    @Autowired private TenantFixtures tenants;
    @Autowired private AuthService auth;
    @Autowired private TaiKhoanCuaToiService cuaToi;
    @Autowired private TaiKhoanService taiKhoan;
    @Autowired private PhienDangNhap phien;
    @Autowired private JwtTokenProvider jwt;
    @Autowired private PasswordEncoder encoder;
    @Autowired private StringRedisTemplate redis;

    private CustomerScopeFixtures world;
    private long userId;
    private String login;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        world.removeWorld(TENANT);
        world.seedWorld(TENANT, "t961");
        world.grantAllPermissions(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        userId = world.userId(TENANT, CustomerScopeFixtures.ROLE_STAFF);
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("UPDATE users SET password_hash = '" + encoder.encode("MatKhauCu1")
                    + "' WHERE id = " + userId);
            try (ResultSet rs = st.executeQuery("SELECT login FROM users WHERE id = " + userId)) {
                rs.next();
                login = rs.getString(1);
            }
        }
        redis.delete("auth:revoked_before:" + userId);
        redis.delete("auth:doi_mat_khau_sai:" + userId);
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        redis.delete("auth:revoked_before:" + userId);
        redis.delete("auth:doi_mat_khau_sai:" + userId);
        world.removeWorld(TENANT);
    }

    @Test
    @DisplayName("tự đổi mật khẩu: giữ phiên hiện tại, thu hồi thiết bị khác; quản trị đặt lại: thu hồi tất cả")
    void doiMatKhauVaThuHoiPhien() throws Exception {
        TokenResponse a = dangNhap("MatKhauCu1");
        TokenResponse b = dangNhap("MatKhauCu1");
        String sidA = jwt.parseToken(a.getAccessToken()).get("sid", String.class);
        String sidB = jwt.parseToken(b.getAccessToken()).get("sid", String.class);
        assertThat(sidA).isNotBlank().isNotEqualTo(sidB);

        // Thiết bị A đổi mật khẩu.
        lamNguoi(CustomerScopeFixtures.ROLE_STAFF);
        assertThat(cuaToi.xem().dangNhap()).isEqualTo(login);
        Thread.sleep(5);
        cuaToi.doiMatKhau(new TaiKhoanCuaToiViews.DoiMatKhau("MatKhauCu1", "MatKhauMoi2"), sidA);

        // B bị thu hồi: refresh bị từ chối, access token bị bộ lọc coi là đã thu hồi.
        assertThatThrownBy(() -> auth.refresh(b.getRefreshToken(), "ip", "B"))
                .isInstanceOf(TokenRefreshException.class);
        assertThat(phien.biThuHoi(userId, sidB, jwt.parseToken(b.getAccessToken()).get("iatMs", Long.class)))
                .isTrue();
        // A dùng tiếp, refresh được.
        assertThat(phien.biThuHoi(userId, sidA, jwt.parseToken(a.getAccessToken()).get("iatMs", Long.class)))
                .isFalse();
        TokenResponse a2 = auth.refresh(a.getRefreshToken(), "ip", "A");
        // Mật khẩu cũ hết dùng, mật khẩu mới đăng nhập được.
        assertThatThrownBy(() -> dangNhap("MatKhauCu1")).isInstanceOf(RuntimeException.class);
        assertThat(dangNhap("MatKhauMoi2").getAccessToken()).isNotBlank();

        // Quản trị đặt lại mật khẩu: thu hồi TẤT CẢ, kể cả A.
        // Quản trị ở cấp CÔNG TY (không gắn CLB) — ACCOUNT_MANAGE kiểm ở phạm vi đơn vị.
        var qt = world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(qt, null, qt.getAuthorities()));
        Thread.sleep(5);
        taiKhoan.datLaiMatKhau(userId, new TaiKhoanViews.DoiMatKhau("MatKhauQt3"));
        assertThatThrownBy(() -> auth.refresh(a2.getRefreshToken(), "ip", "A"))
                .isInstanceOf(TokenRefreshException.class);
    }

    private TokenResponse dangNhap(String matKhau) {
        LoginRequest r = new LoginRequest();
        r.setLogin(login);
        r.setPassword(matKhau);
        r.setTenantId(TENANT);
        return auth.login(r, "127.0.0.1", "IT");
    }

    private void lamNguoi(int slot) {
        var p = world.principal(TENANT, slot, world.branch1(TENANT));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }
}
