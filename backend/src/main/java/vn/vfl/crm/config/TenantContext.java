package vn.vfl.crm.config;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.security.TenantUserPrincipal;

/**
 * Utility to retrieve current tenant/user context from SecurityContextHolder.
 * Used by services and the TenantContextAspect.
 */
public final class TenantContext {

    private TenantContext() {}

    public static TenantUserPrincipal getCurrentPrincipal() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof TenantUserPrincipal principal) {
            return principal;
        }
        throw new IllegalStateException("No authenticated tenant user in security context");
    }

    public static Long getCurrentTenantId() {
        return getCurrentPrincipal().getActiveTenantId();
    }

    public static Long getCurrentUserId() {
        return getCurrentPrincipal().getUserId();
    }

    public static String getCurrentTenantCode() {
        return getCurrentPrincipal().getActiveTenantCode();
    }

    public static boolean hasPermission(String permission) {
        return getCurrentPrincipal().getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals(permission));
    }

    public static boolean hasRole(String role) {
        return getCurrentPrincipal().getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_" + role));
    }
}
