package vn.vfl.crm.service.push;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Sends the queued push messages of one tenant (scheduled, no session) to every active device of the recipient.
 *
 * <ul>
 *   <li>Quiet hours (default 22:00–07:00, Vietnam time): nothing is sent, messages wait until morning.</li>
 *   <li>A user with {@value #SUMMARY_FROM} or more waiting messages gets one summary instead of a burst.</li>
 *   <li>A message is done when a device accepted it, when the user has no device left, or after
 *       {@value #MAX_ATTEMPTS} failed rounds; messages older than a day are dropped.</li>
 *   <li>A device the push service reports gone (404 / 410) is disabled.</li>
 * </ul>
 *
 * <p>Excluded from {@code TenantContextAspect}; sets {@code crm.tenant_id} itself.
 */
@Service
@Slf4j
public class PushOutboxService {

    static final int MAX_ATTEMPTS = 5;
    static final int SUMMARY_FROM = 3;
    private static final int BATCH = 200;
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @PersistenceContext
    private EntityManager em;

    private final PushSender sender;
    private final ObjectMapper json;
    private final LocalTime quietStart;
    private final LocalTime quietEnd;

    public PushOutboxService(PushSender sender, ObjectMapper json,
                             @Value("${crm.jobs.push.quiet-start:22:00}") String quietStart,
                             @Value("${crm.jobs.push.quiet-end:07:00}") String quietEnd) {
        this.sender = sender;
        this.json = json;
        this.quietStart = LocalTime.parse(quietStart);
        this.quietEnd = LocalTime.parse(quietEnd);
    }

    /** One waiting row of push_outbox. */
    record Pending(long id, long userId, String title, String body, String url) {}

    /** What is sent to one user in one round, and which rows it settles. */
    record Message(long userId, List<Long> ids, String title, String body, String url, String tag) {}

    @Transactional
    public int deliver(Long tenantId, OffsetDateTime now) {
        em.createNativeQuery("select set_config('crm.tenant_id', :t, true)")
                .setParameter("t", String.valueOf(tenantId)).getSingleResult();
        em.createNativeQuery("""
                        update push_outbox set sent_at = now(), last_error = 'expired'
                         where tenant_id = :t and sent_at is null and created_at < cast(:now as timestamptz) - interval '1 day'""")
                .setParameter("t", tenantId).setParameter("now", now).executeUpdate();
        if (quiet(now.atZoneSameInstant(VN).toLocalTime(), quietStart, quietEnd)) return 0;

        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        select id, user_id, title, body, url from push_outbox
                         where tenant_id = :t and sent_at is null and attempts < :max
                         order by user_id, id limit :n for update skip locked""")
                .setParameter("t", tenantId).setParameter("max", MAX_ATTEMPTS).setParameter("n", BATCH).getResultList();
        List<Pending> pending = rows.stream().map(r -> new Pending(((Number) r[0]).longValue(), ((Number) r[1]).longValue(),
                (String) r[2], (String) r[3], (String) r[4])).toList();
        int delivered = 0;
        for (Message m : messages(pending)) {
            @SuppressWarnings("unchecked")
            List<Object[]> devices = em.createNativeQuery("""
                            select id, endpoint, p256dh, auth_secret from push_subscriptions
                             where tenant_id = :t and user_id = :u and disabled_at is null""")
                    .setParameter("t", tenantId).setParameter("u", m.userId()).getResultList();
            if (devices.isEmpty()) {
                settle(m.ids(), "no device");
                continue;
            }
            byte[] payload = payload(m);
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
                settle(m.ids(), null);
                delivered++;
            } else {
                em.createNativeQuery("""
                                update push_outbox set attempts = attempts + 1, last_error = :e,
                                       sent_at = case when attempts + 1 >= :max then now() end
                                 where id in (:ids)""")
                        .setParameter("e", error == null ? "no active device" : cut(error, 500))
                        .setParameter("max", MAX_ATTEMPTS).setParameter("ids", m.ids()).executeUpdate();
            }
        }
        if (!pending.isEmpty()) log.debug("Push tenant {}: {} messages, {} delivered", tenantId, pending.size(), delivered);
        return delivered;
    }

    /** True inside the quiet window; the window may cross midnight (22:00–07:00). Equal ends = no quiet hours. */
    static boolean quiet(LocalTime t, LocalTime start, LocalTime end) {
        if (start.equals(end)) return false;
        return start.isBefore(end) ? !t.isBefore(start) && t.isBefore(end) : !t.isBefore(start) || t.isBefore(end);
    }

    /** One message per waiting row, or one summary per user who has {@value #SUMMARY_FROM} or more. */
    static List<Message> messages(List<Pending> pending) {
        Map<Long, List<Pending>> byUser = pending.stream()
                .collect(Collectors.groupingBy(Pending::userId, LinkedHashMap::new, Collectors.toList()));
        List<Message> out = new ArrayList<>();
        byUser.forEach((user, list) -> {
            if (list.size() < SUMMARY_FROM) {
                list.forEach(p -> out.add(new Message(user, List.of(p.id()), p.title(), p.body(), p.url(), "push-" + p.id())));
            } else {
                String titles = list.stream().map(Pending::title).distinct().collect(Collectors.joining(" · "));
                out.add(new Message(user, list.stream().map(Pending::id).toList(), list.size() + " thông báo mới",
                        cut(titles, 300), "/m", "summary-" + user));
            }
        });
        return out;
    }

    private byte[] payload(Message m) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("title", m.title());
        p.put("body", m.body() == null ? "" : m.body());
        p.put("url", m.url() == null ? "/m" : m.url());
        p.put("tag", m.tag());
        try {
            return json.writeValueAsString(p).getBytes(StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private void settle(List<Long> ids, String note) {
        em.createNativeQuery("update push_outbox set sent_at = now(), last_error = :e where id in (:ids)")
                .setParameter("e", note).setParameter("ids", ids).executeUpdate();
    }

    private void touch(String sql, long tenantId, long id) {
        em.createNativeQuery(sql).setParameter("t", tenantId).setParameter("id", id).executeUpdate();
    }

    private static String cut(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }
}
