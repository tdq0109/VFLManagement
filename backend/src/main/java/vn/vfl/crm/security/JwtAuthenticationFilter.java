package vn.vfl.crm.security;

import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Extracts JWT from Authorization header, validates it,
 * and sets up SecurityContext with user principal.
 */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtTokenProvider jwtTokenProvider;

    public JwtAuthenticationFilter(JwtTokenProvider jwtTokenProvider) {
        this.jwtTokenProvider = jwtTokenProvider;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String token = extractToken(request);

        if (StringUtils.hasText(token) && jwtTokenProvider.validateToken(token)) {
            Claims claims = jwtTokenProvider.parseToken(token);

            Long userId = Long.valueOf(claims.getSubject());
            Long tenantId = claims.get("tid", Long.class);
            String tenantCode = claims.get("tcode", String.class);
            String login = claims.get("login", String.class);

            @SuppressWarnings("unchecked")
            List<String> roles = claims.get("roles", List.class);
            @SuppressWarnings("unchecked")
            List<String> permissions = claims.get("permissions", List.class);

            // Build authorities from JWT claims (no DB lookup needed)
            Set<SimpleGrantedAuthority> authorities = new LinkedHashSet<>();
            if (roles != null) {
                roles.forEach(r -> authorities.add(new SimpleGrantedAuthority("ROLE_" + r)));
            }
            if (permissions != null) {
                permissions.forEach(p -> authorities.add(new SimpleGrantedAuthority(p)));
            }
            // Branch roles come from the claim through readBranchRoles(): it tolerates a
            // malformed key or a non-list value instead of throwing inside the security filter,
            // where an exception costs the whole request its authentication.

            // Build a lightweight principal from JWT (no password needed)
            TenantUserPrincipal principal = new TenantUserPrincipal(
                    userId, login, null, true,
                    readTenants(claims.get("tenants")),
                    tenantId, tenantCode,
                    roles != null ? new LinkedHashSet<>(roles) : Set.of(),
                    permissions != null ? new LinkedHashSet<>(permissions) : Set.of(),
                    readBranchRoles(claims.get("branchRoles"))
            );

            UsernamePasswordAuthenticationToken authentication =
                    new UsernamePasswordAuthenticationToken(principal, null, authorities);
            authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
            SecurityContextHolder.getContext().setAuthentication(authentication);
        }

        filterChain.doFilter(request, response);
    }

    private String extractToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (StringUtils.hasText(header) && header.startsWith("Bearer ")) {
            return header.substring(7);
        }
        return null;
    }

    /**
     * Claim "branchRoles" = {"<branchId>": ["ROLE", ...]} (khoá JSON là chuỗi).
     * Cần cho phạm vi CLB (màn Lead, /auth/me).
     */
    static Map<Long, Set<String>> readBranchRoles(Object claim) {
        Map<Long, Set<String>> out = new LinkedHashMap<>();
        if (claim instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> e : map.entrySet()) {
                try {
                    Long branchId = Long.valueOf(String.valueOf(e.getKey()));
                    Set<String> codes = new LinkedHashSet<>();
                    if (e.getValue() instanceof Collection<?> values) {
                        values.forEach(v -> codes.add(String.valueOf(v)));
                    }
                    out.put(branchId, codes);
                } catch (NumberFormatException ignored) {
                    // khoá không phải id chi nhánh → bỏ qua
                }
            }
        }
        return out;
    }

    /** Claim "tenants" = [{"id":1,"code":"VFL","name":"..."}]. */
    static List<TenantUserPrincipal.TenantInfo> readTenants(Object claim) {
        List<TenantUserPrincipal.TenantInfo> out = new ArrayList<>();
        if (claim instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof Map<?, ?> t && t.get("id") != null) {
                    try {
                        out.add(new TenantUserPrincipal.TenantInfo(
                                Long.valueOf(String.valueOf(t.get("id"))),
                                t.get("code") == null ? null : String.valueOf(t.get("code")),
                                t.get("name") == null ? null : String.valueOf(t.get("name"))));
                    } catch (NumberFormatException ignored) {
                        // bỏ qua phần tử sai định dạng
                    }
                }
            }
        }
        return out;
    }
}
