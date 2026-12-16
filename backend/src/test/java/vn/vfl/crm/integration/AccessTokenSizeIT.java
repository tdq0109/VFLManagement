package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import vn.vfl.crm.dto.auth.LoginRequest;
import vn.vfl.crm.dto.auth.TokenResponse;
import vn.vfl.crm.security.JwtAuthenticationFilter;
import vn.vfl.crm.security.JwtTokenProvider;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.auth.AuthService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * An account holding every permission must get an access token that fits in a browser cookie (4096 bytes,
 * name and attributes included). The token used to embed the permission list; with ~150 codes it overflowed,
 * the browser dropped the cookie and the frontend looped on /api/auth/lam-moi. The filter now loads the
 * permissions server-side, so the request still carries all of them.
 */
@RequiresTestDatabase
@DisplayName("Access token of a full-permission account fits in a cookie")
class AccessTokenSizeIT {

    private static final long TENANT = 962L;
    /** Room left for the cookie name, Path, Max-Age, SameSite, HttpOnly, Secure. */
    private static final int MAX_TOKEN_LENGTH = 3800;

    @Autowired private TenantFixtures tenants;
    @Autowired private AuthService auth;
    @Autowired private JwtTokenProvider jwt;
    @Autowired private JwtAuthenticationFilter filter;
    @Autowired private PasswordEncoder encoder;

    private CustomerScopeFixtures world;
    private String login;
    private int permissionCount;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        world.removeWorld(TENANT);
        world.seedWorld(TENANT, "t962");
        world.grantAllPermissions(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        long userId = world.userId(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("UPDATE users SET password_hash = '" + encoder.encode("MatKhau1")
                    + "' WHERE id = " + userId);
            try (ResultSet rs = st.executeQuery("SELECT login FROM users WHERE id = " + userId)) {
                rs.next();
                login = rs.getString(1);
            }
            try (ResultSet rs = st.executeQuery("SELECT count(*) FROM permissions")) {
                rs.next();
                permissionCount = rs.getInt(1);
            }
        }
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        world.removeWorld(TENANT);
    }

    @Test
    @DisplayName("token stays small and the filter still grants every permission")
    void fullPermissionAccount() throws Exception {
        LoginRequest r = new LoginRequest();
        r.setLogin(login);
        r.setPassword("MatKhau1");
        r.setTenantId(TENANT);
        TokenResponse tokens = auth.login(r, "127.0.0.1", "IT");

        assertThat(tokens.getUser().getPermissions()).hasSizeGreaterThanOrEqualTo(permissionCount);
        assertThat(tokens.getAccessToken()).hasSizeLessThan(MAX_TOKEN_LENGTH);
        assertThat(jwt.parseToken(tokens.getAccessToken()).get("permissions")).isNull();

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/auth/me");
        request.addHeader("Authorization", "Bearer " + tokens.getAccessToken());
        Authentication[] seen = new Authentication[1];
        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain() {
            @Override
            public void doFilter(jakarta.servlet.ServletRequest req, jakarta.servlet.ServletResponse res) {
                seen[0] = SecurityContextHolder.getContext().getAuthentication();
            }
        });

        assertThat(seen[0]).isNotNull();
        TenantUserPrincipal principal = (TenantUserPrincipal) seen[0].getPrincipal();
        assertThat(principal.getPermissions())
                .containsExactlyInAnyOrderElementsOf(tokens.getUser().getPermissions());
        assertThat(seen[0].getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .containsAll(tokens.getUser().getPermissions());
    }
}
