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

    /** Thuộc tính request mang sid (phiên đăng nhập) của access token — đổi mật khẩu giữ phiên này. */
    public static final String ATTR_SID = "crm.sid";

    private final JwtTokenProvider jwtTokenProvider;
    /* ObjectProvider: lát web của test (@WebMvcTest) không nạp service / Redis — khi đó bỏ qua kiểm
       thu hồi; ứng dụng thật luôn có bean này. */
    private final org.springframework.beans.factory.ObjectProvider<vn.vfl.crm.service.auth.PhienDangNhap> phienDangNhap;
    /* Same reason as phienDangNhap: absent in web-slice tests. */
    private final org.springframework.beans.factory.ObjectProvider<SessionPermissions> sessionPermissions;

    public JwtAuthenticationFilter(JwtTokenProvider jwtTokenProvider,
                                   org.springframework.beans.factory.ObjectProvider<vn.vfl.crm.service.auth.PhienDangNhap> phienDangNhap,
                                   org.springframework.beans.factory.ObjectProvider<SessionPermissions> sessionPermissions) {
        this.jwtTokenProvider = jwtTokenProvider;
        this.phienDangNhap = phienDangNhap;
        this.sessionPermissions = sessionPermissions;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String token = extractToken(request);

        if (StringUtils.hasText(token) && jwtTokenProvider.validateToken(token)) {
            Claims claims = jwtTokenProvider.parseToken(token);

            Long userId = Long.valueOf(claims.getSubject());
            String sid = claims.get("sid", String.class);
            /* Phiên đã bị thu hồi (đổi / đặt lại mật khẩu, khoá tài khoản): không xác thực — request
               đi tiếp như chưa đăng nhập và nhận 401, client phải đăng nhập lại. Không chờ token hết hạn. */
            Long iatMs = claims.get("iatMs", Long.class);
            if (daThuHoi(userId, sid, iatMs != null ? new java.util.Date(iatMs) : claims.getIssuedAt())) {
                filterChain.doFilter(request, response);
                return;
            }
            if (sid != null) request.setAttribute(ATTR_SID, sid);
            Long tenantId = claims.get("tid", Long.class);
            String tenantCode = claims.get("tcode", String.class);
            String login = claims.get("login", String.class);

            @SuppressWarnings("unchecked")
            List<String> roles = claims.get("roles", List.class);
            @SuppressWarnings("unchecked")
            List<String> permissions = claims.get("permissions", List.class);
            /* Tokens issued since the claim was dropped (cookie size limit) carry no permissions: load them
               server-side. A token issued before still carries the claim and keeps using it until it expires. */
            if (permissions == null) {
                SessionPermissions loader = sessionPermissions.getIfAvailable();
                if (loader != null) {
                    long issuedAtMs = iatMs != null ? iatMs
                            : claims.getIssuedAt() != null ? claims.getIssuedAt().getTime() : 0L;
                    permissions = List.copyOf(loader.of(userId, tenantId, issuedAtMs,
                            claims.getExpiration().getTime()));
                }
            }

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
                    readBranchRoles(claims.get("branchRoles")),
                    Boolean.TRUE.equals(claims.get("moiClb", Boolean.class)),
                    quyenRieng(claims.get("quyenRieng")),
                    tenantRoles(claims.get("tenantRoles"))
            );

            UsernamePasswordAuthenticationToken authentication =
                    new UsernamePasswordAuthenticationToken(principal, null, authorities);
            authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
            SecurityContextHolder.getContext().setAuthentication(authentication);
        }

        filterChain.doFilter(request, response);
    }

    /**
     * Redis không trả lời thì cho qua (log cảnh báo): access token chỉ sống 15 phút và refresh
     * vẫn bị chặn ở {@code AuthService.refresh}; chặn hết khi Redis chập chờn là làm sập mọi màn.
     */
    private boolean daThuHoi(Long userId, String sid, java.util.Date iat) {
        try {
            vn.vfl.crm.service.auth.PhienDangNhap p = phienDangNhap.getIfAvailable();
            return p != null && p.biThuHoi(userId, sid, iat == null ? 0L : iat.getTime());
        } catch (RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger(JwtAuthenticationFilter.class)
                    .warn("Không kiểm được thu hồi phiên (Redis): {}", e.getMessage());
            return false;
        }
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

    /** Claim {@code quyenRieng} (V55): danh sách mã; sai kiểu thì coi như không có, không ném trong bộ lọc. */
    static Set<String> quyenRieng(Object claim) {
        if (!(claim instanceof java.util.Collection<?> ds)) return Set.of();
        Set<String> out = new LinkedHashSet<>();
        for (Object o : ds) {
            if (o instanceof String ma && !ma.isBlank()) out.add(ma);
        }
        return out;
    }

    /**
     * Claim {@code tenantRoles}: roles assigned at tenant level. Absent (older token) or malformed
     * returns {@code null}, so PermissionEvaluator keeps its previous inference.
     */
    static Set<String> tenantRoles(Object claim) {
        if (!(claim instanceof java.util.Collection<?> list)) return null;
        Set<String> out = new LinkedHashSet<>();
        for (Object o : list) {
            if (o instanceof String code && !code.isBlank()) out.add(code);
        }
        return out;
    }
}
