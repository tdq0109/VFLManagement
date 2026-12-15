package vn.vfl.crm.service.push;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.push.PushViews;
import vn.vfl.crm.exception.ProblemException;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Web Push devices of the signed-in user, and the queue other services write to ({@link #enqueue}); every new
 * bell notification is queued by {@code ThongBaoGhi}. A scheduled job ({@link PushOutboxService}) does the sending.
 *
 * <p>Off when the VAPID keys are not configured: subscribing is refused and nothing is queued, so in-app
 * notifications keep working alone.
 */
@Service
public class PushService {

    /** Push services of Chrome / Edge / Android, Firefox, Safari / iOS and Windows. Anything else is refused. */
    private static final Set<String> HOSTS = Set.of("fcm.googleapis.com", "updates.push.services.mozilla.com",
            "web.push.apple.com");
    private static final List<String> HOST_SUFFIXES = List.of(".push.apple.com", ".notify.windows.com",
            ".push.services.mozilla.com");

    @PersistenceContext
    private EntityManager em;

    private final String publicKey;

    public PushService(@Value("${app.push.vapid-public-key:}") String publicKey,
                       @Value("${app.push.vapid-private-key:}") String privateKey) {
        this.publicKey = publicKey.isBlank() || privateKey.isBlank() ? "" : publicKey.strip();
    }

    public boolean enabled() {
        return !publicKey.isEmpty();
    }

    @PreAuthorize("isAuthenticated()")
    public PushViews.Config config() {
        return new PushViews.Config(enabled(), enabled() ? publicKey : null);
    }

    /** Save this device for me; the same endpoint signed in by someone else moves to me. */
    @Transactional
    @PreAuthorize("isAuthenticated()")
    public PushViews.Result subscribe(PushViews.SubscriptionInput in) {
        if (!enabled()) throw new ProblemException(409, "Máy chủ chưa bật thông báo đẩy.");
        String endpoint = in.endpoint() == null ? "" : in.endpoint().strip();
        if (!allowedEndpoint(endpoint)) {
            throw new ProblemException(400, "Địa chỉ nhận thông báo không hợp lệ.",
                    Map.of("endpoint", List.of("Trình duyệt này chưa được hỗ trợ.")));
        }
        String p256dh = in.keys() == null ? null : in.keys().p256dh();
        String auth = in.keys() == null ? null : in.keys().auth();
        if (!validKey(p256dh, 65) || !validKey(auth, 16)) {
            throw new ProblemException(400, "Khoá thiết bị không hợp lệ.", Map.of("keys", List.of("Bật lại thông báo.")));
        }
        String ua = in.userAgent() == null ? null : in.userAgent().substring(0, Math.min(300, in.userAgent().length()));
        em.createNativeQuery("""
                        insert into push_subscriptions (tenant_id, user_id, endpoint, p256dh, auth_secret, user_agent)
                        values (:t, :u, :e, :k, :a, :ua)
                        on conflict (tenant_id, endpoint) do update
                           set user_id = excluded.user_id, p256dh = excluded.p256dh,
                               auth_secret = excluded.auth_secret, user_agent = excluded.user_agent,
                               updated_at = now(), disabled_at = null""")
                .setParameter("t", TenantContext.getCurrentTenantId()).setParameter("u", TenantContext.getCurrentUserId())
                .setParameter("e", endpoint).setParameter("k", p256dh.strip()).setParameter("a", auth.strip())
                .setParameter("ua", ua).executeUpdate();
        return new PushViews.Result(true);
    }

    /** Turn notifications off on this device (only my own subscription). */
    @Transactional
    @PreAuthorize("isAuthenticated()")
    public PushViews.Result unsubscribe(PushViews.EndpointInput in) {
        em.createNativeQuery("""
                        update push_subscriptions set disabled_at = now(), updated_at = now()
                         where tenant_id = :t and user_id = :u and endpoint = :e and disabled_at is null""")
                .setParameter("t", TenantContext.getCurrentTenantId()).setParameter("u", TenantContext.getCurrentUserId())
                .setParameter("e", in.endpoint() == null ? "" : in.endpoint().strip()).executeUpdate();
        return new PushViews.Result(true);
    }

    /** Send myself a test notification. */
    @Transactional
    @PreAuthorize("isAuthenticated()")
    public PushViews.Result test() {
        if (!enabled()) throw new ProblemException(409, "Máy chủ chưa bật thông báo đẩy.");
        if (!enqueue(TenantContext.getCurrentTenantId(), TenantContext.getCurrentUserId(), "Thông báo thử",
                "Thiết bị này đã nhận được thông báo của VFL.", "/m")) {
            throw new ProblemException(409, "Tài khoản chưa bật thông báo trên thiết bị nào.");
        }
        return new PushViews.Result(true);
    }

    /**
     * Queue a notification for a user, in the caller's transaction. Queued only when push is on and the user has
     * at least one active device; returns whether it was queued.
     */
    public boolean enqueue(Long tenantId, Long userId, String title, String body, String url) {
        if (!enabled() || tenantId == null || userId == null) return false;
        int n = em.createNativeQuery("""
                        insert into push_outbox (tenant_id, user_id, title, body, url)
                        select :t, :u, :ti, :b, :url
                         where exists (select 1 from push_subscriptions s
                                        where s.tenant_id = :t and s.user_id = :u and s.disabled_at is null)""")
                .setParameter("t", tenantId).setParameter("u", userId)
                .setParameter("ti", cut(title, 200)).setParameter("b", cut(body, 500)).setParameter("url", cut(url, 300))
                .executeUpdate();
        return n > 0;
    }

    /** Push is on and the user has at least one device that allowed notifications. */
    public boolean hasDevice(Long tenantId, Long userId) {
        if (!enabled()) return false;
        Number n = (Number) em.createNativeQuery("select count(*) from push_subscriptions "
                        + "where tenant_id = :t and user_id = :u and disabled_at is null")
                .setParameter("t", tenantId).setParameter("u", userId).getSingleResult();
        return n.longValue() > 0;
    }

    static boolean allowedEndpoint(String endpoint) {
        try {
            URI u = URI.create(endpoint);
            String host = u.getHost();
            return "https".equals(u.getScheme()) && host != null && u.getUserInfo() == null
                    && (u.getPort() == -1 || u.getPort() == 443) && endpoint.length() <= 1000
                    && (HOSTS.contains(host) || HOST_SUFFIXES.stream().anyMatch(host::endsWith));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static boolean validKey(String b64, int length) {
        if (b64 == null || b64.isBlank() || b64.length() > 200) return false;
        try {
            return WebPushCrypto.unb64(b64).length == length;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static String cut(String s, int max) {
        return s == null ? null : s.length() > max ? s.substring(0, max) : s;
    }
}
