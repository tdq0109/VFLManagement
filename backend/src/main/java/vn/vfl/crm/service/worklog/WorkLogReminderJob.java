package vn.vfl.crm.service.worklog;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.List;

/** Runs the work log reminder every 5 minutes, tenant by tenant. Off with {@code crm.jobs.work-log-reminder.enabled=false}. */
@Component
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(name = "crm.jobs.work-log-reminder.enabled", havingValue = "true", matchIfMissing = true)
public class WorkLogReminderJob {

    private final JdbcTemplate jdbcTemplate;
    private final WorkLogReminderService reminders;

    @Scheduled(fixedDelayString = "${crm.jobs.work-log-reminder.period-ms:300000}",
            initialDelayString = "${crm.jobs.work-log-reminder.initial-delay-ms:120000}")
    public void run() {
        List<Long> tenants = jdbcTemplate.queryForList("SELECT id FROM tenants WHERE status = 'active' ORDER BY id", Long.class);
        OffsetDateTime now = OffsetDateTime.now();
        for (Long t : tenants) {
            try {
                reminders.remind(t, now);
            } catch (RuntimeException e) {
                log.warn("Work log reminder failed for tenant {}: {}", t, e.toString());
            }
        }
    }
}
