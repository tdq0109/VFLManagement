package vn.vfl.crm.security;

import lombok.Getter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Custom UserDetails carrying multi-tenant context.
 * Roles are prefixed with ROLE_, permissions are raw codes.
 */
@Getter
public class TenantUserPrincipal implements UserDetails {

    private final Long userId;
    private final String login;
    private final String passwordHash;
    private final boolean active;

    // All tenants this user belongs to (for tenant switching)
    private final List<TenantInfo> tenants;

    // Currently active tenant context
    private final Long activeTenantId;
    private final String activeTenantCode;

    // Merged roles & permissions for the active tenant
    private final Set<String> roles;
    private final Set<String> permissions;
    private final Map<Long, Set<String>> branchRoles; // branchId → role codes

    /**
     * V53 — "Làm việc ở mọi CLB" (cờ của vai trò hoặc ngoại lệ của nhân viên). Khi bật, {@link #branchRoles}
     * đã được mở rộng ra mọi CLB đang hoạt động lúc đăng nhập; cờ này cho biết thêm: thao tác KHÔNG gắn CLB
     * (chọn "Tất cả CLB") được tính theo các vai trò có ở mọi CLB — xem PermissionEvaluator.
     */
    private final boolean moiClb;

    /**
     * V55 — quyền riêng của tài khoản ({@code user_permissions}), ngoài quyền của vai trò. Đã có sẵn trong
     * {@link #permissions}; tách riêng để PermissionEvaluator biết nó áp ở mọi CLB tài khoản làm việc.
     */
    private final Set<String> quyenRieng;

    /**
     * Roles assigned at tenant level ({@code tenant_user_roles}), before branch roles are merged into
     * {@link #roles}. {@code null} when unknown (token issued before this claim existed): the
     * evaluator then falls back to "a role not held at any branch is tenant-level".
     */
    private final Set<String> tenantRoles;

    private final Collection<? extends GrantedAuthority> authorities;

    public TenantUserPrincipal(Long userId, String login, String passwordHash, boolean active,
                                List<TenantInfo> tenants,
                                Long activeTenantId, String activeTenantCode,
                                Set<String> roles, Set<String> permissions,
                                Map<Long, Set<String>> branchRoles) {
        this(userId, login, passwordHash, active, tenants, activeTenantId, activeTenantCode, roles, permissions,
                branchRoles, false);
    }

    public TenantUserPrincipal(Long userId, String login, String passwordHash, boolean active,
                                List<TenantInfo> tenants,
                                Long activeTenantId, String activeTenantCode,
                                Set<String> roles, Set<String> permissions,
                                Map<Long, Set<String>> branchRoles, boolean moiClb) {
        this(userId, login, passwordHash, active, tenants, activeTenantId, activeTenantCode, roles, permissions,
                branchRoles, moiClb, Set.of());
    }

    public TenantUserPrincipal(Long userId, String login, String passwordHash, boolean active,
                                List<TenantInfo> tenants,
                                Long activeTenantId, String activeTenantCode,
                                Set<String> roles, Set<String> permissions,
                                Map<Long, Set<String>> branchRoles, boolean moiClb, Set<String> quyenRieng) {
        this(userId, login, passwordHash, active, tenants, activeTenantId, activeTenantCode, roles, permissions,
                branchRoles, moiClb, quyenRieng, null);
    }

    public TenantUserPrincipal(Long userId, String login, String passwordHash, boolean active,
                                List<TenantInfo> tenants,
                                Long activeTenantId, String activeTenantCode,
                                Set<String> roles, Set<String> permissions,
                                Map<Long, Set<String>> branchRoles, boolean moiClb, Set<String> quyenRieng,
                                Set<String> tenantRoles) {
        this.userId = userId;
        this.login = login;
        this.passwordHash = passwordHash;
        this.active = active;
        this.tenants = tenants;
        this.activeTenantId = activeTenantId;
        this.activeTenantCode = activeTenantCode;
        this.roles = roles;
        this.permissions = permissions;
        this.branchRoles = branchRoles;
        this.moiClb = moiClb;
        this.quyenRieng = quyenRieng == null ? Set.of() : Set.copyOf(quyenRieng);
        this.tenantRoles = tenantRoles == null ? null : Set.copyOf(tenantRoles);

        // Build Spring Security authorities: ROLE_xxx + permission codes
        Set<GrantedAuthority> auths = new LinkedHashSet<>();
        roles.forEach(r -> auths.add(new SimpleGrantedAuthority("ROLE_" + r)));
        permissions.forEach(p -> auths.add(new SimpleGrantedAuthority(p)));
        this.authorities = Collections.unmodifiableSet(auths);
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return authorities;
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return login;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return active;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return active;
    }

    /**
     * Tenant summary for the login response.
     */
    public record TenantInfo(Long id, String code, String name) {}
}
