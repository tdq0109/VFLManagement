package vn.vfl.crm.security;

import io.jsonwebtoken.*;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;

/**
 * JWT token generation and validation using HMAC-SHA256.
 */
@Component
public class JwtTokenProvider {

    private final SecretKey signingKey;
    private final long accessTokenExpiryMs;
    private final long refreshTokenExpiryMs;
    private final SecureRandom secureRandom = new SecureRandom();

    public JwtTokenProvider(
            @Value("${app.jwt.secret}") String secret,
            @Value("${app.jwt.access-token-expiry-minutes}") long accessMinutes,
            @Value("${app.jwt.refresh-token-expiry-days}") long refreshDays) {
        this.signingKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(secret));
        this.accessTokenExpiryMs = accessMinutes * 60 * 1000;
        this.refreshTokenExpiryMs = refreshDays * 24 * 60 * 60 * 1000;
    }

    /**
     * Generate JWT access token with user claims.
     */
    public String generateAccessToken(TenantUserPrincipal principal) {
        return generateAccessToken(principal, null);
    }

    /**
     * @param sid phiên đăng nhập (family refresh token) — claim {@code sid}, để thu hồi theo phiên
     *            ({@code PhienDangNhap}): đổi mật khẩu giữ phiên hiện tại, thu hồi phiên khác.
     */
    public String generateAccessToken(TenantUserPrincipal principal, String sid) {
        Instant now = Instant.now();
        Instant expiry = now.plusMillis(accessTokenExpiryMs);

        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("tid", principal.getActiveTenantId());
        if (sid != null) claims.put("sid", sid);
        /* iat chuẩn JWT chỉ tới GIÂY; thu hồi phiên so mốc tới mili-giây (PhienDangNhap) nên ghi thêm. */
        claims.put("iatMs", now.toEpochMilli());
        claims.put("tcode", principal.getActiveTenantCode());
        claims.put("login", principal.getLogin());
        claims.put("roles", List.copyOf(principal.getRoles()));
        /* No "permissions" claim: an ADMIN holding every permission made the token larger than the 4096-byte
           browser cookie limit, the frontend lost its access cookie and looped on /api/auth/lam-moi.
           JwtAuthenticationFilter loads the permissions server-side instead (SessionPermissions). */
        claims.put("branchRoles", principal.getBranchRoles());
        if (principal.getTenantRoles() != null) claims.put("tenantRoles", List.copyOf(principal.getTenantRoles()));
        if (principal.isMoiClb()) claims.put("moiClb", true);
        if (!principal.getQuyenRieng().isEmpty()) claims.put("quyenRieng", List.copyOf(principal.getQuyenRieng()));

        // Tenant list for frontend context switching
        List<Map<String, Object>> tenantList = principal.getTenants().stream()
                .map(t -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", t.id());
                    m.put("code", t.code());
                    m.put("name", t.name());
                    return m;
                }).toList();
        claims.put("tenants", tenantList);

        return Jwts.builder()
                .subject(String.valueOf(principal.getUserId()))
                .claims(claims)
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiry))
                .signWith(signingKey, Jwts.SIG.HS256)
                .compact();
    }

    /**
     * Generate a cryptographically random refresh token (Base64url, 256-bit).
     */
    public String generateRefreshToken() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * Parse and validate JWT, returning the claims.
     */
    public Claims parseToken(String token) {
        return Jwts.parser()
                .verifyWith(signingKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    /**
     * Validate a JWT token. Returns true if valid and not expired.
     */
    public boolean validateToken(String token) {
        try {
            parseToken(token);
            return true;
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }

    public Long getUserIdFromToken(String token) {
        return Long.valueOf(parseToken(token).getSubject());
    }

    public Long getTenantIdFromToken(String token) {
        return parseToken(token).get("tid", Long.class);
    }

    public long getAccessTokenExpiryMs() {
        return accessTokenExpiryMs;
    }

    public long getRefreshTokenExpiryMs() {
        return refreshTokenExpiryMs;
    }
}
