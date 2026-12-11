package vn.vfl.crm.service.worklog;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.service.push.PushService;
import vn.vfl.crm.service.thongbao.ThongBaoGhi;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * Automatic reminder to submit the daily work log (scheduled, no session). An employee who has not submitted the
 * log of today is reminded once:
 * <ul>
 *   <li>{@code after-shift-minutes} after the end of their last shift of today, or</li>
 *   <li>from {@code evening-time} on, when they clocked in today without a shift on the roster.</li>
 * </ul>
 * The reminder is an in-app notification ({@link WorkLogService#REMINDER_EVENT}, one open per employee and day,
 * closed on submit) plus a push message when push is on.
 *
 * <p>Excluded from {@code TenantContextAspect}; sets {@code crm.tenant_id} itself.
 */
@Service
public class WorkLogReminderService {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @PersistenceContext
    private EntityManager em;

    private final ThongBaoGhi notifications;
    private final PushService push;
    private final int afterShiftMinutes;
    private final LocalTime eveningTime;

    public WorkLogReminderService(ThongBaoGhi notifications, PushService push,
                                  @Value("${crm.jobs.work-log-reminder.after-shift-minutes:10}") int afterShiftMinutes,
                                  @Value("${crm.jobs.work-log-reminder.evening-time:21:00}") String eveningTime) {
        this.notifications = notifications;
        this.push = push;
        this.afterShiftMinutes = afterShiftMinutes;
        this.eveningTime = LocalTime.parse(eveningTime);
    }

    /** @return the number of employees reminded now. */
    @Transactional
    public int remind(Long tenantId, OffsetDateTime now) {
        em.createNativeQuery("select set_config('crm.tenant_id', :t, true)")
                .setParameter("t", String.valueOf(tenantId)).getSingleResult();
        LocalDate day = now.atZoneSameInstant(VN).toLocalDate();
        OffsetDateTime from = day.atStartOfDay(VN).toOffsetDateTime();
        boolean evening = !now.atZoneSameInstant(VN).toLocalTime().isBefore(eveningTime);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        select e.id, u.id, e.home_branch_id
                          from employees e
                          join users u on u.tenant_id = e.tenant_id and u.employee_id = e.id and u.is_active
                         where e.tenant_id = :t and e.employment_status in ('active', 'on_leave')
                           and not exists (select 1 from work_logs l
                                            where l.tenant_id = :t and l.employee_id = e.id and l.log_date = :day
                                              and l.status = 'submitted')
                           and ((select max(s.ends_at) from employee_shifts s
                                  where s.tenant_id = :t and s.employee_id = e.id and s.status <> 'cancelled'
                                    and s.starts_at >= :from and s.starts_at < :to) <= :cutoff
                                or (:evening and exists (select 1 from employee_attendance a
                                                          where a.tenant_id = :t and a.employee_id = e.id
                                                            and a.clock_in_at >= :from and a.clock_in_at < :to)))""")
                .setParameter("t", tenantId).setParameter("day", day).setParameter("from", from)
                .setParameter("to", from.plusDays(1)).setParameter("cutoff", now.minusMinutes(afterShiftMinutes))
                .setParameter("evening", evening).getResultList();
        String entity = WorkLogService.reminderEntity(day);
        String title = "Nhắc gửi nhật ký công việc";
        String body = "Ca làm hôm nay đã xong. Mở Kế hoạch & nhật ký để ghi việc đã làm và gửi.";
        int reminded = 0;
        for (Object[] r : rows) {
            long employeeId = ((Number) r[0]).longValue();
            long userId = ((Number) r[1]).longValue();
            Long branchId = r[2] == null ? null : ((Number) r[2]).longValue();
            /* An open reminder of the day (sent earlier, or by a manager) blocks a new one: no push either. */
            if (notifications.gui(tenantId, List.of(userId), new ThongBaoGhi.Viec(WorkLogService.REMINDER_EVENT, entity,
                    employeeId, branchId, "info", title, body, null)) > 0) {
                push.enqueue(tenantId, userId, title, body, WorkLogService.REMINDER_URL);
                reminded++;
            }
        }
        return reminded;
    }
}
