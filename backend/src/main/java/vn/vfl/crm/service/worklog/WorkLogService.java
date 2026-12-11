package vn.vfl.crm.service.worklog;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.hr.MeViews;
import vn.vfl.crm.dto.worklog.WorkLogViews;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.entity.worklog.DailyTask;
import vn.vfl.crm.entity.worklog.WorkLog;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.auth.UserProfileService;
import vn.vfl.crm.service.hr.MyHrService;
import vn.vfl.crm.service.push.PushService;
import vn.vfl.crm.service.thongbao.ThongBaoGhi;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Daily work log and daily plan of the signed-in employee ("Của tôi" on the Mobile app).
 *
 * <p>Hours worked are read from the day's attendance, never typed. Saving a log after it was submitted keeps it
 * submitted. An open task whose due date has passed carries over to today's plan until it is done.
 */
@Service
@RequiredArgsConstructor
public class WorkLogService {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final int MAX_TEXT = 4000;
    private static final int MAX_TASK = 300;

    @PersistenceContext
    private EntityManager em;

    private final MyHrService attendance;
    private final ThongBaoGhi notifications;
    private final PushService push;

    /** In-app notification of a log reminder: one open per employee per day, closed when the log is submitted. */
    public static final String REMINDER_EVENT = "work_log.reminder";
    public static final String REMINDER_URL = "/m/work-log";
    private static final int REMIND_AGAIN_MINUTES = 60;
    private static final DateTimeFormatter DAY_MONTH = DateTimeFormatter.ofPattern("dd/MM");

    /** Entity type of the reminder: the day is part of it, so each day has its own reminder. */
    public static String reminderEntity(LocalDate day) {
        return "work_log:" + day;
    }

    /** My log of a day (default today); status "none" when nothing was saved yet. */
    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public WorkLogViews.WorkLogDay myLog(String date) {
        Employee me = self();
        LocalDate day = parseDay(date, "date");
        WorkLog log = find(me, day);
        return view(me, day, log);
    }

    @Transactional
    @PreAuthorize("isAuthenticated()")
    public WorkLogViews.WorkLogDay saveLog(WorkLogViews.WorkLogInput in) {
        Employee me = self();
        LocalDate day = parseDay(in.date(), "date");
        if (day.isAfter(today())) {
            throw field(400, "Không ghi nhật ký cho ngày chưa tới.", "date", "Ngày chưa tới.");
        }
        String done = text(in.workDone(), "workDone");
        String support = text(in.supportNeeded(), "supportNeeded");
        OffsetDateTime now = OffsetDateTime.now();
        WorkLog log = find(me, day);
        if (log == null) {
            /* IDENTITY ids insert on persist, so every NOT NULL column is set before it. */
            log = WorkLog.builder().tenant(tenant()).employee(me).logDate(day).template(template()).workDone(done)
                    .supportNeeded(support).status("draft").createdAt(now).updatedAt(now).build();
            em.persist(log);
        } else {
            log.setTemplate(template());
            log.setWorkDone(done);
            log.setSupportNeeded(support);
            log.setUpdatedAt(now);
        }
        notifications.dong(tenantId(), REMINDER_EVENT, reminderEntity(day), me.getId());
        return view(me, day, log);
    }

    /** Lock the log of a day as submitted; it needs some "work done" text first. */
    @Transactional
    @PreAuthorize("isAuthenticated()")
    public WorkLogViews.WorkLogDay submitLog(WorkLogViews.SubmitInput in) {
        Employee me = self();
        LocalDate day = parseDay(in.date(), "date");
        WorkLog log = find(me, day);
        if (log == null || log.getWorkDone() == null || log.getWorkDone().isBlank()) {
            throw field(400, "Nhập việc đã làm trước khi gửi nhật ký.", "workDone", "Chưa nhập việc đã làm.");
        }
        if (!"submitted".equals(log.getStatus())) {
            OffsetDateTime now = OffsetDateTime.now();
            log.setStatus("submitted");
            log.setSubmittedAt(now);
            log.setUpdatedAt(now);
        }
        notifications.dong(tenantId(), REMINDER_EVENT, reminderEntity(day), me.getId());
        return view(me, day, log);
    }

    /** Today's plan: open tasks due today or earlier (or without a date), overdue ones first. */
    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public WorkLogViews.DailyPlan myPlan() {
        Employee me = self();
        LocalDate today = today();
        List<DailyTask> open = em.createQuery("select t from DailyTask t where t.tenant.id = :t and t.employee.id = :e "
                        + "and t.done = false and (t.dueDate is null or t.dueDate <= :today) "
                        + "order by t.dueDate asc nulls last, t.id", DailyTask.class)
                .setParameter("t", tenantId()).setParameter("e", me.getId()).setParameter("today", today)
                .getResultList();
        long doneToday = em.createQuery("select count(t) from DailyTask t where t.tenant.id = :t and t.employee.id = :e "
                        + "and t.done = true and t.doneAt >= :from", Long.class)
                .setParameter("t", tenantId()).setParameter("e", me.getId())
                .setParameter("from", today.atStartOfDay(VN).toOffsetDateTime()).getSingleResult();
        WorkLog log = find(me, today);
        List<WorkLogViews.TaskItem> items = open.stream().map(t -> item(t, today)).toList();
        int overdue = (int) items.stream().filter(WorkLogViews.TaskItem::overdue).count();
        return new WorkLogViews.DailyPlan(today.toString(), template(), log == null ? "none" : log.getStatus(),
                overdue, (int) doneToday, items);
    }

    @Transactional
    @PreAuthorize("isAuthenticated()")
    public WorkLogViews.TaskItem addTask(WorkLogViews.TaskInput in) {
        Employee me = self();
        String content = in.content() == null ? "" : in.content().strip();
        if (content.isEmpty() || content.length() > MAX_TASK) {
            throw field(400, "Nội dung việc không hợp lệ.", "content", "Nhập nội dung việc, tối đa " + MAX_TASK + " ký tự.");
        }
        LocalDate due = in.dueDate() == null || in.dueDate().isBlank() ? null : parseDay(in.dueDate(), "dueDate");
        DailyTask task = DailyTask.builder().tenant(tenant()).employee(me).content(content).dueDate(due)
                .createdAt(OffsetDateTime.now()).build();
        em.persist(task);
        return item(task, today());
    }

    /** Mark one of my own tasks done or open again. */
    @Transactional
    @PreAuthorize("isAuthenticated()")
    public WorkLogViews.TaskItem setTaskDone(String id, boolean done) {
        Employee me = self();
        DailyTask task = em.createQuery("select t from DailyTask t where t.id = :id and t.tenant.id = :t "
                        + "and t.employee.id = :e", DailyTask.class)
                .setParameter("id", parseId(id)).setParameter("t", tenantId()).setParameter("e", me.getId())
                .getResultStream().findFirst().orElseThrow(() -> new ProblemException(404, "Không tìm thấy việc của bạn."));
        task.setDone(done);
        task.setDoneAt(done ? OffsetDateTime.now() : null);
        return item(task, today());
    }

    /** Manager view of a club on a day: who submitted the log and who has overdue tasks. */
    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('HR_VIEW')")
    public WorkLogViews.TeamDay team(String branchId, String date) {
        long branch = inScope(branchId);
        LocalDate day = parseDay(date, "date");
        List<Employee> people = em.createQuery("select e from Employee e where e.tenant.id = :t and e.homeBranch.id = :b "
                        + "and e.employmentStatus in ('active','on_leave') order by e.fullName", Employee.class)
                .setParameter("t", tenantId()).setParameter("b", branch).getResultList();
        Map<Long, WorkLog> logs = new HashMap<>();
        Map<Long, Long> overdue = new HashMap<>();
        if (!people.isEmpty()) {
            List<Long> ids = people.stream().map(Employee::getId).toList();
            em.createQuery("select l from WorkLog l where l.tenant.id = :t and l.logDate = :d and l.employee.id in :ids",
                            WorkLog.class)
                    .setParameter("t", tenantId()).setParameter("d", day).setParameter("ids", ids).getResultList()
                    .forEach(l -> logs.put(l.getEmployee().getId(), l));
            for (Object[] r : em.createQuery("select t.employee.id, count(t) from DailyTask t where t.tenant.id = :t "
                            + "and t.done = false and t.dueDate < :d and t.employee.id in :ids group by t.employee.id",
                            Object[].class)
                    .setParameter("t", tenantId()).setParameter("d", day).setParameter("ids", ids).getResultList()) {
                overdue.put((Long) r[0], (Long) r[1]);
            }
        }
        List<WorkLogViews.TeamRow> rows = people.stream().map(e -> {
            WorkLog l = logs.get(e.getId());
            return new WorkLogViews.TeamRow(String.valueOf(e.getId()), e.getFullName(), l == null ? null : l.getTemplate(),
                    l == null ? "none" : l.getStatus(), l == null ? null : l.getSubmittedAt(),
                    overdue.getOrDefault(e.getId(), 0L).intValue(), l == null ? null : l.getWorkDone(),
                    l == null ? null : l.getSupportNeeded());
        }).toList();
        int submitted = (int) rows.stream().filter(r -> "submitted".equals(r.status())).count();
        return new WorkLogViews.TeamDay(day.toString(), String.valueOf(branch), submitted, rows);
    }

    /**
     * A manager reminds one employee of the club to submit the log of a day: an in-app notification, and a push
     * message on the employee's devices when push is on. At most once an hour per employee and day.
     */
    @Transactional
    @PreAuthorize("hasAuthority('HR_VIEW')")
    public WorkLogViews.RemindResult remind(WorkLogViews.RemindInput in) {
        long branch = inScope(in.branchId());
        LocalDate day = parseDay(in.date(), "date");
        if (day.isAfter(today())) throw new ProblemException(400, "Không nhắc cho ngày chưa tới.");
        long employeeId = parseId(in.employeeId());
        Employee e = em.createQuery("select e from Employee e where e.id = :id and e.tenant.id = :t and e.homeBranch.id = :b",
                        Employee.class)
                .setParameter("id", employeeId).setParameter("t", tenantId()).setParameter("b", branch)
                .getResultStream().findFirst().orElseThrow(() -> new ProblemException(404, "Không tìm thấy nhân viên ở CLB này."));
        WorkLog log = find(e, day);
        if (log != null && "submitted".equals(log.getStatus())) {
            throw new ProblemException(409, "Nhân viên đã gửi nhật ký ngày này.");
        }
        Long userId = em.createQuery("select u.id from User u where u.tenant.id = :t and u.employee.id = :e and u.isActive = true",
                        Long.class)
                .setParameter("t", tenantId()).setParameter("e", employeeId).getResultStream().findFirst()
                .orElseThrow(() -> new ProblemException(400, "Nhân viên chưa có tài khoản đăng nhập để nhận nhắc."));
        String entity = reminderEntity(day);
        Object last = em.createNativeQuery("select max(created_at) from notifications where tenant_id = :t "
                        + "and recipient_user_id = :u and event_code = :ev and entity_type = :et and entity_id = :id")
                .setParameter("t", tenantId()).setParameter("u", userId).setParameter("ev", REMINDER_EVENT)
                .setParameter("et", entity).setParameter("id", employeeId).getSingleResult();
        OffsetDateTime lastAt = toOffset(last);
        if (lastAt != null && lastAt.isAfter(OffsetDateTime.now().minusMinutes(REMIND_AGAIN_MINUTES))) {
            throw new ProblemException(409, "Đã nhắc lúc " + lastAt.atZoneSameInstant(VN).toLocalTime().withSecond(0).withNano(0)
                    + ". Nhắc lại sau " + REMIND_AGAIN_MINUTES + " phút.");
        }
        /* Close the open reminder first, so this one shows again as new and unread. */
        notifications.dong(tenantId(), REMINDER_EVENT, entity, employeeId);
        String title = "Quản lý nhắc gửi nhật ký";
        String body = "Bạn chưa gửi nhật ký công việc ngày " + day.format(DAY_MONTH) + ". Mở Kế hoạch & nhật ký để gửi.";
        notifications.gui(tenantId(), List.of(userId), new ThongBaoGhi.Viec(REMINDER_EVENT, entity, employeeId, branch,
                "warning", title, body, null));
        boolean pushed = push.enqueue(tenantId(), userId, title, body, REMINDER_URL);
        return new WorkLogViews.RemindResult(OffsetDateTime.now(), pushed);
    }

    // ---------------------------------------------------------------------------------------------------------

    /** The club id when the caller may see it (club scope of the roles, or every club). */
    private long inScope(String branchId) {
        long branch = parseId(branchId);
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        if (!UserProfileService.isAllLocations(p.getRoles()) && !p.getBranchRoles().containsKey(branch)) {
            throw new ProblemException(403, "Bạn không có quyền với CLB này.");
        }
        return branch;
    }

    private static OffsetDateTime toOffset(Object v) {
        if (v == null) return null;
        if (v instanceof OffsetDateTime o) return o;
        if (v instanceof java.time.Instant i) return i.atOffset(java.time.ZoneOffset.UTC);
        if (v instanceof java.sql.Timestamp ts) return ts.toInstant().atOffset(java.time.ZoneOffset.UTC);
        throw new IllegalStateException("Unexpected timestamp type " + v.getClass());
    }

    private WorkLogViews.WorkLogDay view(Employee me, LocalDate day, WorkLog log) {
        return new WorkLogViews.WorkLogDay(day.toString(), log == null ? template() : log.getTemplate(), hours(day),
                log == null ? "none" : log.getStatus(), log == null ? null : log.getWorkDone(),
                log == null ? null : log.getSupportNeeded(), log == null ? null : log.getSubmittedAt());
    }

    /** Hours between clock-in and clock-out of the day; a still-open session counts up to now, today only. */
    private Double hours(LocalDate day) {
        MeViews.MyAttendanceDay a = attendance.myAttendance(day.toString());
        if (a == null || a.clockInAt() == null) return null;
        OffsetDateTime end = a.clockOutAt() != null ? a.clockOutAt() : day.equals(today()) ? OffsetDateTime.now() : null;
        if (end == null) return null;
        return Math.round(Duration.between(a.clockInAt(), end).toMinutes() / 60.0 * 100) / 100.0;
    }

    private WorkLog find(Employee me, LocalDate day) {
        return em.createQuery("select l from WorkLog l where l.tenant.id = :t and l.employee.id = :e and l.logDate = :d",
                        WorkLog.class)
                .setParameter("t", tenantId()).setParameter("e", me.getId()).setParameter("d", day)
                .getResultStream().findFirst().orElse(null);
    }

    private WorkLogViews.TaskItem item(DailyTask t, LocalDate today) {
        boolean overdue = !t.isDone() && t.getDueDate() != null && t.getDueDate().isBefore(today);
        return new WorkLogViews.TaskItem(String.valueOf(t.getId()), t.getContent(),
                t.getDueDate() == null ? null : t.getDueDate().toString(), t.isDone(), overdue);
    }

    /** Template by the signed-in person's role: coaches, sales (and their leads), everyone else operations. */
    private String template() {
        String role = UserProfileService.feRole(TenantContext.getCurrentPrincipal().getRoles());
        return switch (role) {
            case "coach", "pt_manager" -> "coach";
            case "sale", "leader", "marketing" -> "sale";
            default -> "operations";
        };
    }

    private Employee self() {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        return em.createQuery("select e from User u join u.employee e where u.id = :u and u.tenant.id = :t", Employee.class)
                .setParameter("u", p.getUserId()).setParameter("t", p.getActiveTenantId())
                .getResultStream().findFirst().orElseThrow(() -> new ProblemException(400,
                        "Tài khoản chưa gắn hồ sơ nhân viên — nhờ quản trị gắn trong màn Tài khoản."));
    }

    private Tenant tenant() {
        return em.getReference(Tenant.class, tenantId());
    }

    private Long tenantId() {
        return TenantContext.getCurrentTenantId();
    }

    private static LocalDate today() {
        return LocalDate.now(VN);
    }

    private static LocalDate parseDay(String s, String field) {
        if (s == null || s.isBlank()) return today();
        try {
            return LocalDate.parse(s);
        } catch (DateTimeParseException e) {
            throw field(400, "Ngày không hợp lệ.", field, "Dùng định dạng năm-tháng-ngày.");
        }
    }

    private static long parseId(String s) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException | NullPointerException e) {
            throw new ProblemException(404, "Không tìm thấy.");
        }
    }

    private static String text(String s, String field) {
        if (s == null) return null;
        String v = s.strip();
        if (v.length() > MAX_TEXT) {
            throw field(400, "Nội dung quá dài.", field, "Tối đa " + MAX_TEXT + " ký tự.");
        }
        return v.isEmpty() ? null : v;
    }

    private static ProblemException field(int status, String title, String field, String msg) {
        return new ProblemException(status, title, Map.of(field, List.of(msg)));
    }
}
