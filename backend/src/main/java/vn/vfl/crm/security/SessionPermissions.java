package vn.vfl.crm.security;

import org.springframework.stereotype.Component;
import vn.vfl.crm.service.auth.AuthService;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Permission codes of an access token, loaded from the DB once per token and kept in memory until the token
 * expires.
 *
 * <p>The token used to carry them as a claim, but an account holding every permission pushed it past the
 * 4096-byte browser cookie limit. The cache key includes the token's issue instant, so each token sees the
 * permissions as of its first request — the same "frozen for the token's lifetime" behaviour as the claim,
 * and a refreshed token picks up role changes as before.
 */
@Component
public class SessionPermissions {

    /** Above this many entries, expired ones are swept on the next insert. */
    private static final int SWEEP_THRESHOLD = 5_000;

    private record Entry(Set<String> permissions, long expiresAtMs) {}

    private final AuthService authService;
    private final Map<String, Entry> cache = new ConcurrentHashMap<>();

    public SessionPermissions(AuthService authService) {
        this.authService = authService;
    }

    /**
     * @param issuedAtMs  issue instant of the token (claim {@code iatMs}), distinguishing tokens of one user
     * @param expiresAtMs expiry of the token; the entry is dropped after it
     */
    public Set<String> of(Long userId, Long tenantId, long issuedAtMs, long expiresAtMs) {
        String key = userId + ":" + tenantId + ":" + issuedAtMs;
        long now = System.currentTimeMillis();
        Entry hit = cache.get(key);
        if (hit != null && hit.expiresAtMs() > now) return hit.permissions();

        Set<String> permissions = Set.copyOf(authService.sessionPermissions(tenantId, userId));
        if (cache.size() >= SWEEP_THRESHOLD) cache.values().removeIf(e -> e.expiresAtMs() <= now);
        cache.put(key, new Entry(permissions, expiresAtMs));
        return permissions;
    }
}
