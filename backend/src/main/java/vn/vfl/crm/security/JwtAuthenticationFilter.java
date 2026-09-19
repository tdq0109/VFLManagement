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
            // Extract branch roles from JWT
            @SuppressWarnings("unchecked")
            Map<String, ?> branchRolesRaw = claims.get("branchRoles", Map.class);
            Map<Long, Set<String>> branchRoles = new LinkedHashMap<>();
            if (branchRolesRaw != null) {
                branchRolesRaw.forEach((k, v) -> {
                    Long branchId = Long.valueOf(k);
                    @SuppressWarnings("unchecked")
                    List<String> roleList = (List<String>) v;
                    branchRoles.put(branchId, new LinkedHashSet<>(roleList));
                });
            }

            // Build a lightweight principal from JWT (no password needed)
            TenantUserPrincipal principal = new TenantUserPrincipal(
                    userId, login, null, true,
                    List.of(), // tenants not needed in filter
                    tenantId, tenantCode,
                    roles != null ? new LinkedHashSet<>(roles) : Set.of(),
                    permissions != null ? new LinkedHashSet<>(permissions) : Set.of(),
                    branchRoles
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
}
