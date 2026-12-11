package vn.vfl.crm.service.push;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Sends the queued push messages of one tenant (scheduled, no session): every active device of the recipient.
 * A message is done when at least one device accepted it, when the user has no device left, or after
 * {@value #MAX_ATTEMPTS} failed rounds; messages older than a day are dropped. A device the push service reports
 * gone (404 / 410) is disabled.
 *
 * <p>Excluded from {@code TenantContextAspect}; sets {@code crm.tenant_id} itself.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PushOutboxService {

    static final int MAX_ATTEMPTS = 5;
    private static final int BATCH = 50;

    @PersistenceContext
    private EntityManager em;

    private final PushSender sender;
    private final ObjectMapper json;

    @Transactional
    public int deliver(Long tenantId) {
        em.createNativeQuery("select set_config('crm.tenant_id', :t, true)")
                .setParameter("t", String.valueOf(tenantId)).getSingleResult();
        em.createNativeQuery("""
                        update push_outbox set sent_at = now(), last_error = 'expired'
                         where tenant_id = :t and sent_at is null and created_at < now() - interval '1 day'""")
                .setParameter("t", tenantId).executeUpdate();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        select id, user_id, title, body, url from push_outbox
                         where tenant_id = :t and sent_at is null and attempts < :max
                         order by id limit :n for update skip locked""")
                .setParameter("t", tenantId).setParameter("max", MAX_ATTEMPTS).setParameter("n", BATCH).getResultList();
        int delivered = 0;
        for (Object[] r : rows) {
            long id = ((Number) r[0]).longValue();
            long userId = ((Number) r[1]).longValue();
            byte[] payload = payload((String) r[2], (String) r[3], (String) r[4], id);
            @SuppressWarnings("unchecked")
            List<Object[]> devices = em.createNativeQuery("""
                            select id, endpoint, p256dh, auth_secret from push_subscriptions
                             where tenant_id = :t and user_id = :u and disabled_at is null""")
                    .setParameter("t", tenantId).setParameter("u", userId).getResultList();
            if (devices.isEmpty()) {
                finish(id, "no device");
                continue;
            }
            boolean ok = false;
            String error = null;
            for (Object[] d : devices) {
                long subId = ((Number) d[0]).longValue();
                int status;
                try {
                    status = sender.send((String) d[1], (String) d[2], (String) d[3], payload);
                } catch (Exception e) {
                    error = e.getClass().getSimpleName() + ": " + e.getMessage();
                    continue;
                }
                if (status >= 200 && status < 300) {
                    ok = true;
                    touch("update push_subscriptions set last_success_at = now() where tenant_id = :t and id = :id",
                            tenantId, subId);
                } else if (status == 404 || status == 410) {
                    touch("update push_subscriptions set disabled_at = now(), updated_at = now() "
                            + "where tenant_id = :t and id = :id", tenantId, subId);
                } else {
                    error = "HTTP " + status;
                }
            }
            if (ok) {
                finish(id, null);
                delivered++;
            } else {
                em.createNativeQuery("""
                                update push_outbox set attempts = attempts + 1, last_error = :e,
                                       sent_at = case when attempts + 1 >= :max then now() end
                                 where id = :id""")
                        .setParameter("e", error == null ? "no active device" : cut(error)).setParameter("max", MAX_ATTEMPTS)
                        .setParameter("id", id).executeUpdate();
            }
        }
        if (!rows.isEmpty()) log.debug("Push tenant {}: {}/{} delivered", tenantId, delivered, rows.size());
        return delivered;
    }

    private byte[] payload(String title, String body, String url, long id) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("title", title);
        m.put("body", body == null ? "" : body);
        m.put("url", url == null ? "/m" : url);
        m.put("tag", "push-" + id);
        try {
            return json.writeValueAsString(m).getBytes(StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private void finish(long id, String note) {
        em.createNativeQuery("update push_outbox set sent_at = now(), last_error = :e where id = :id")
                .setParameter("e", note).setParameter("id", id).executeUpdate();
    }

    private void touch(String sql, long tenantId, long id) {
        em.createNativeQuery(sql).setParameter("t", tenantId).setParameter("id", id).executeUpdate();
    }

    private static String cut(String s) {
        return s.length() > 500 ? s.substring(0, 500) : s;
    }
}
