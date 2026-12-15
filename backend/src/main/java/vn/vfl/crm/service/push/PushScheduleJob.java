package vn.vfl.crm.service.push;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.List;

/** Sends queued push messages every 30 seconds, tenant by tenant. Off with {@code crm.jobs.push.enabled=false}. */
@Component
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(name = "crm.jobs.push.enabled", havingValue = "true", matchIfMissing = true)
public class PushScheduleJob {

    private final JdbcTemplate jdbcTemplate;
    private final PushService push;
    private final PushOutboxService outbox;

    @Scheduled(fixedDelayString = "${crm.jobs.push.period-ms:30000}", initialDelayString = "${crm.jobs.push.initial-delay-ms:60000}")
    public void run() {
        if (!push.enabled()) return;
        List<Long> tenants = jdbcTemplate.queryForList("SELECT id FROM tenants WHERE status = 'active' ORDER BY id", Long.class);
        OffsetDateTime now = OffsetDateTime.now();
        for (Long t : tenants) {
            try {
                outbox.deliver(t, now);
            } catch (RuntimeException e) {
                log.warn("Push failed for tenant {}: {}", t, e.toString());
            }
        }
    }
}
