package vn.vfl.crm.service.pos;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.crm.lead.LeadFlow;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Automatic cash sessions (V73, rule of 03/12/2026).
 *
 * <ul>
 *   <li>Between the opening and closing hour (club time, default 06:00–22:00) the main register of every
 *       active club has an open session. The automatic session has no holder ({@code cashier_user_id} NULL):
 *       anyone with {@code SHIFT_OPEN_CLOSE} at the club works in it.</li>
 *   <li>From the closing hour, and for any session left open from an earlier day, the session is closed
 *       with counted cash = expected cash and a "not counted" note.</li>
 *   <li>A day whose sessions are all closed gets its day closing saved automatically, waiting for a
 *       manager / accountant to review it. Days with blockers (pending void request, unverified payment)
 *       are left for the manual "Chốt ngày".</li>
 *   <li>From the 1st of a month the previous month's summary is saved per club.</li>
 * </ul>
 *
 * <p>Every method works on one tenant inside the caller's transaction and expects {@code crm.tenant_id}
 * to be set (by the user session, or by {@link CashSessionAutomationJob}). No method here is
 * {@code @Transactional}, so the scheduler thread never meets {@code TenantContextAspect}.
 */
@Component
@Slf4j
public class CashSessionAutomation {

    static final String NOT_COUNTED_NOTE = "Hệ thống tự đóng ca lúc hết giờ — két chưa đếm, tiền đếm lấy bằng số kỳ vọng.";
    static final String STALE_NOTE = "Hệ thống tự đóng ca còn mở từ ngày trước — két chưa đếm, tiền đếm lấy bằng số kỳ vọng.";

    @PersistenceContext
    private EntityManager em;

    private final AuditService auditService;
    private final LocalTime openAt;
    private final LocalTime closeAt;

    public CashSessionAutomation(AuditService auditService,
                                 @Value("${crm.jobs.cash-session.open-time:06:00}") String openAt,
                                 @Value("${crm.jobs.cash-session.close-time:22:00}") String closeAt) {
        this.auditService = auditService;
        this.openAt = LocalTime.parse(openAt);
        this.closeAt = LocalTime.parse(closeAt);
    }

    LocalTime openAt() {
        return openAt;
    }

    LocalTime closeAt() {
        return closeAt;
    }

    /** True when the club-local time is inside the working hours [open, close). */
    boolean withinHours(LocalTime t) {
        return !t.isBefore(openAt) && t.isBefore(closeAt);
    }

    /* ════════════════════════ Job entry ════════════════════════ */

    /** Active clubs of a tenant. */
    public List<Long> activeBranches(long tenantId) {
        List<Long> ids = new ArrayList<>();
        for (Object o : em.createNativeQuery("select id from branches where tenant_id = :t and is_active order by id")
                .setParameter("t", tenantId).getResultList()) {
            ids.add(((Number) o).longValue());
        }
        return ids;
    }

    /** One pass for one club: close stale / finished sessions, close days, open today's session, monthly summary. */
    public void runForBranch(long tenantId, long branch, Instant now) {
        ZonedDateTime local = now.atZone(zoneOf(tenantId, branch));
        LocalDate today = local.toLocalDate();
        boolean afterClose = !local.toLocalTime().isBefore(closeAt);

        lockBranch(tenantId, branch);
        Session open = openSession(tenantId, branch);
        if (open != null && (open.businessDate().isBefore(today) || afterClose)) {
            closeAutomatically(tenantId, open, open.businessDate().isBefore(today) ? STALE_NOTE : NOT_COUNTED_NOTE);
            open = null;
        }
        closeDays(tenantId, branch, today, afterClose);
        if (open == null && withinHours(local.toLocalTime()) && !dayClosed(tenantId, branch, today)) {
            openAutomatically(tenantId, branch, today);
        }
        saveMonthSummary(tenantId, branch, today.withDayOfMonth(1).minusMonths(1));
    }

    /* ════════════════════════ Sessions ════════════════════════ */

    record Session(long id, String code, Long cashierId, long openingCash, LocalDate businessDate) {}

    /** The open session of the main register, or null. */
    Session openSession(long tenantId, long branch) {
        List<?> rows = em.createNativeQuery("""
                        select id, session_code, cashier_user_id, opening_cash, business_date from cash_sessions
                         where tenant_id = :t and branch_id = :b and register_code = :k and status = 'open'
                         for update
                        """)
                .setParameter("t", tenantId).setParameter("b", branch).setParameter("k", CaThuNganService.KET_MAC_DINH)
                .getResultList();
        if (rows.isEmpty()) return null;
        Object[] r = (Object[]) rows.getFirst();
        return new Session(((Number) r[0]).longValue(), (String) r[1],
                r[2] == null ? null : ((Number) r[2]).longValue(), CaThuNganService.vnd(r[3]), toDate(r[4]));
    }

    /** Same advisory lock as opening a session by hand, so the job and a cashier never race. */
    void lockBranch(long tenantId, long branch) {
        em.createNativeQuery("select pg_advisory_xact_lock(cast(:a as int), cast(:b as int))")
                .setParameter("a", (int) tenantId).setParameter("b", ("cash_sessions:" + branch).hashCode())
                .getSingleResult();
    }

    /**
     * Inserts an open session for business day {@code day}. {@code cashierId} null = automatic session.
     * The caller holds {@link #lockBranch}. Throws 409 when a session is already open or the day is closed.
     */
    long insertSession(long tenantId, long branch, LocalDate day, Long cashierId, long openingCash, long handoverFrom) {
        List<?> open = em.createNativeQuery("""
                        select c.session_code, coalesce(e.full_name, u.login, 'tự động')
                          from cash_sessions c
                          left join users u on u.tenant_id = c.tenant_id and u.id = c.cashier_user_id
                          left join employees e on e.tenant_id = u.tenant_id and e.id = u.employee_id
                         where c.tenant_id = :t and c.branch_id = :b and c.register_code = :k and c.status = 'open'
                        """)
                .setParameter("t", tenantId).setParameter("b", branch).setParameter("k", CaThuNganService.KET_MAC_DINH)
                .getResultList();
        if (!open.isEmpty()) {
            Object[] r = (Object[]) open.getFirst();
            throw ProblemException.conflict("CLB đang có ca " + r[0] + " (" + r[1]
                    + ") chưa đóng. Đóng ca đó, hoặc bấm Chuyển ca để nhận ca.");
        }
        if (dayClosed(tenantId, branch, day)) {
            throw ProblemException.conflict("Ngày " + day + " của CLB đã chốt, không mở thêm ca.");
        }
        String clubCode = (String) em.createNativeQuery("select code from branches where tenant_id = :t and id = :b")
                .setParameter("t", tenantId).setParameter("b", branch).getSingleResult();
        long count = ((Number) em.createNativeQuery("""
                        select count(*) from cash_sessions where tenant_id = :t and branch_id = :b and business_date = :d
                        """)
                .setParameter("t", tenantId).setParameter("b", branch).setParameter("d", day)
                .getSingleResult()).longValue();
        String code = "CA-" + clubCode + "-" + day.format(DateTimeFormatter.BASIC_ISO_DATE) + "-" + (count + 1);

        long id = nextId("cash_sessions");
        try {
            em.createNativeQuery("""
                            insert into cash_sessions (id, tenant_id, branch_id, register_code, session_code, business_date,
                                                       cashier_user_id, status, opened_at, opening_cash, handover_from_id,
                                                       auto_opened)
                            values (:id, :t, :b, :k, :code, :d, cast(nullif(:u, 0) as bigint), 'open', now(), :cash,
                                    cast(nullif(:from, 0) as bigint), :auto)
                            """)
                    .setParameter("id", id).setParameter("t", tenantId).setParameter("b", branch)
                    .setParameter("k", CaThuNganService.KET_MAC_DINH).setParameter("code", code).setParameter("d", day)
                    .setParameter("u", cashierId == null ? 0L : cashierId)
                    .setParameter("cash", BigDecimal.valueOf(openingCash))
                    .setParameter("from", handoverFrom).setParameter("auto", cashierId == null)
                    .executeUpdate();
        } catch (RuntimeException e) {
            throw CaThuNganService.doiLoiDb(e);
        }
        return id;
    }

    /** Opens today's automatic session; opening cash = cash counted at the end of the last session. */
    long openAutomatically(long tenantId, long branch, LocalDate today) {
        List<?> last = em.createNativeQuery("""
                        select counted_cash from cash_sessions
                         where tenant_id = :t and branch_id = :b and register_code = :k and status = 'closed'
                         order by closed_at desc limit 1
                        """)
                .setParameter("t", tenantId).setParameter("b", branch).setParameter("k", CaThuNganService.KET_MAC_DINH)
                .getResultList();
        long opening = last.isEmpty() || last.getFirst() == null ? 0 : CaThuNganService.vnd(last.getFirst());
        long id = insertSession(tenantId, branch, today, null, opening, 0);
        auditService.logHeThong(tenantId, "CashSession", id, "AUTO_OPEN", null,
                Map.of("ngay", today.toString(), "tienDauCa", opening));
        return id;
    }

    /** Closes a session with counted cash = expected cash. */
    void closeAutomatically(long tenantId, Session s, String note) {
        long expected = s.openingCash() + cashMovement(tenantId, s.id());
        try {
            em.createNativeQuery("""
                            update cash_sessions
                               set status = 'closed', closed_at = greatest(now(), opened_at), closed_by = null,
                                   auto_closed = true, counted_cash = :cash, expected_cash = :cash,
                                   close_note = :note, updated_at = now()
                             where tenant_id = :t and id = :c and status = 'open'
                            """)
                    .setParameter("cash", BigDecimal.valueOf(Math.max(0, expected))).setParameter("note", note)
                    .setParameter("t", tenantId).setParameter("c", s.id())
                    .executeUpdate();
        } catch (RuntimeException e) {
            throw CaThuNganService.doiLoiDb(e);
        }
        auditService.logHeThong(tenantId, "CashSession", s.id(), "AUTO_CLOSE", null,
                Map.of("ngay", s.businessDate().toString(), "tienKyVong", expected));
    }

    /** Cash in − cash out of a session (pending + confirmed). */
    long cashMovement(long tenantId, long sessionId) {
        return CaThuNganService.vnd(em.createNativeQuery("""
                        select coalesce(sum(case direction when 'refund' then -amount else amount end), 0)
                          from payments
                         where tenant_id = :t and cash_session_id = :c and method = 'cash'
                           and status in ('pending', 'confirmed')
                        """)
                .setParameter("t", tenantId).setParameter("c", sessionId).getSingleResult());
    }

    /* ════════════════════════ Day closings ════════════════════════ */

    /** Saves the day closing of every past day (and today after the closing hour) whose sessions are all closed. */
    void closeDays(long tenantId, long branch, LocalDate today, boolean afterClose) {
        List<?> days = em.createNativeQuery("""
                        select distinct c.business_date from cash_sessions c
                         where c.tenant_id = :t and c.branch_id = :b
                           and c.business_date >= :from and c.business_date <= :to
                           and not exists (select 1 from cash_day_closings k where k.tenant_id = c.tenant_id
                                             and k.branch_id = c.branch_id and k.business_date = c.business_date)
                           and not exists (select 1 from cash_sessions o where o.tenant_id = c.tenant_id
                                             and o.branch_id = c.branch_id and o.business_date = c.business_date
                                             and o.status = 'open')
                         order by 1
                        """)
                .setParameter("t", tenantId).setParameter("b", branch)
                .setParameter("from", today.minusDays(31)).setParameter("to", afterClose ? today : today.minusDays(1))
                .getResultList();
        for (Object d : days) {
            LocalDate day = toDate(d);
            String blocker = dayBlocker(tenantId, branch, day);
            if (blocker != null) {
                log.info("Day {} of branch {} (tenant {}) not closed automatically: {}", day, branch, tenantId, blocker);
                continue;
            }
            insertAutoDayClosing(tenantId, branch, day);
        }
    }

    /** Why a day cannot be closed (same rules as the manual "Chốt ngày", minus the per-session review). */
    String dayBlocker(long tenantId, long branch, LocalDate day) {
        long voids = ((Number) em.createNativeQuery("""
                        select count(*) from payment_void_requests r
                          join cash_sessions c on c.tenant_id = r.tenant_id and c.id = r.cash_session_id
                         where r.tenant_id = :t and r.status = 'pending' and c.branch_id = :b and c.business_date = :d
                        """)
                .setParameter("t", tenantId).setParameter("b", branch).setParameter("d", day)
                .getSingleResult()).longValue();
        if (voids > 0) return voids + " pending void request(s)";
        long pending = ((Number) em.createNativeQuery("""
                        select count(*) from payments p
                          join cash_sessions c on c.tenant_id = p.tenant_id and c.id = p.cash_session_id
                         where p.tenant_id = :t and c.branch_id = :b and c.business_date = :d and p.status = 'pending'
                        """)
                .setParameter("t", tenantId).setParameter("b", branch).setParameter("d", day)
                .getSingleResult()).longValue();
        if (pending > 0) return pending + " unverified payment(s)";
        return null;
    }

    void insertAutoDayClosing(long tenantId, long branch, LocalDate day) {
        Object[] totals = (Object[]) em.createNativeQuery("""
                        select count(distinct c.id),
                               coalesce(sum(case when p.method = 'cash' then x.so end), 0),
                               coalesce(sum(case when p.method = 'bank_transfer' then x.so end), 0),
                               coalesce(sum(case when p.method = 'card' then x.so end), 0),
                               coalesce(sum(case when p.method not in ('cash', 'bank_transfer', 'card') then x.so end), 0)
                          from cash_sessions c
                          left join payments p on p.tenant_id = c.tenant_id and p.cash_session_id = c.id
                                              and p.status in ('pending', 'confirmed')
                          left join lateral (select case p.direction when 'refund' then -p.amount else p.amount end so) x on true
                         where c.tenant_id = :t and c.branch_id = :b and c.business_date = :d
                        """)
                .setParameter("t", tenantId).setParameter("b", branch).setParameter("d", day).getSingleResult();
        Object[] cash = (Object[]) em.createNativeQuery("""
                        select coalesce(sum(expected_cash), 0), coalesce(sum(counted_cash), 0)
                          from cash_sessions where tenant_id = :t and branch_id = :b and business_date = :d
                        """)
                .setParameter("t", tenantId).setParameter("b", branch).setParameter("d", day).getSingleResult();
        long id = nextId("cash_day_closings");
        em.createNativeQuery("""
                        insert into cash_day_closings (id, tenant_id, branch_id, business_date, closed_at, closed_by, is_auto,
                                                       session_count, cash_total, transfer_total, card_total,
                                                       other_total, expected_cash, counted_cash, note)
                        values (:id, :t, :b, :d, now(), null, true, :sc, :cash, :transfer, :card, :other, :expected,
                                :counted, :note)
                        """)
                .setParameter("id", id).setParameter("t", tenantId).setParameter("b", branch).setParameter("d", day)
                .setParameter("sc", ((Number) totals[0]).intValue())
                .setParameter("cash", totals[1]).setParameter("transfer", totals[2]).setParameter("card", totals[3])
                .setParameter("other", totals[4]).setParameter("expected", cash[0]).setParameter("counted", cash[1])
                .setParameter("note", "Hệ thống tự chốt ngày — chờ Quản lý CLB / Kế toán duyệt.")
                .executeUpdate();
        auditService.logHeThong(tenantId, "CashDayClosing", id, "AUTO_CLOSE_DAY", null,
                Map.of("ngay", day.toString(), "soCa", ((Number) totals[0]).intValue()));
    }

    boolean dayClosed(long tenantId, long branch, LocalDate day) {
        return !em.createNativeQuery("""
                        select 1 from cash_day_closings where tenant_id = :t and branch_id = :b and business_date = :d
                        """)
                .setParameter("t", tenantId).setParameter("b", branch).setParameter("d", day)
                .getResultList().isEmpty();
    }

    /* ════════════════════════ Monthly summary ════════════════════════ */

    /**
     * Saves the summary of the month starting at {@code monthStart} once. Payments belong to the month by
     * {@code paid_at} in club time, like the accountant's monthly reconciliation (PAY-23).
     */
    void saveMonthSummary(long tenantId, long branch, LocalDate monthStart) {
        boolean exists = !em.createNativeQuery("""
                        select 1 from cash_month_summaries where tenant_id = :t and branch_id = :b and month_start = :m
                        """)
                .setParameter("t", tenantId).setParameter("b", branch).setParameter("m", monthStart)
                .getResultList().isEmpty();
        if (exists) return;
        Object[] p = (Object[]) em.createNativeQuery("""
                        select coalesce(sum(case when p.direction <> 'refund' and p.method = 'cash' then p.amount end), 0),
                               coalesce(sum(case when p.direction <> 'refund' and p.method = 'bank_transfer' then p.amount end), 0),
                               coalesce(sum(case when p.direction <> 'refund' and p.method = 'card' then p.amount end), 0),
                               coalesce(sum(case when p.direction <> 'refund'
                                                  and p.method not in ('cash', 'bank_transfer', 'card') then p.amount end), 0),
                               coalesce(sum(case when p.direction = 'refund' then p.amount end), 0),
                               count(*)
                          from payments p
                          join orders o on o.tenant_id = p.tenant_id and o.id = p.order_id
                          join branches b on b.tenant_id = o.tenant_id and b.id = o.branch_id
                         where p.tenant_id = :t and o.branch_id = :b and p.status = 'confirmed'
                           and cast(p.paid_at at time zone b.timezone as date) >= :m
                           and cast(p.paid_at at time zone b.timezone as date) < :next
                        """)
                .setParameter("t", tenantId).setParameter("b", branch)
                .setParameter("m", monthStart).setParameter("next", monthStart.plusMonths(1)).getSingleResult();
        Object[] d = (Object[]) em.createNativeQuery("""
                        select count(*), count(*) filter (where is_auto and reviewed_at is null),
                               coalesce(sum(expected_cash), 0), coalesce(sum(counted_cash), 0)
                          from cash_day_closings
                         where tenant_id = :t and branch_id = :b and business_date >= :m and business_date < :next
                        """)
                .setParameter("t", tenantId).setParameter("b", branch)
                .setParameter("m", monthStart).setParameter("next", monthStart.plusMonths(1)).getSingleResult();
        long id = nextId("cash_month_summaries");
        em.createNativeQuery("""
                        insert into cash_month_summaries (id, tenant_id, branch_id, month_start, cash_in, transfer_in, card_in,
                                                          other_in, refund_out, payment_count, closed_day_count,
                                                          unreviewed_day_count, expected_cash, counted_cash)
                        values (:id, :t, :b, :m, :cash, :transfer, :card, :other, :refund, :pc, :dc, :udc, :expected, :counted)
                        """)
                .setParameter("id", id).setParameter("t", tenantId).setParameter("b", branch).setParameter("m", monthStart)
                .setParameter("cash", p[0]).setParameter("transfer", p[1]).setParameter("card", p[2])
                .setParameter("other", p[3]).setParameter("refund", p[4]).setParameter("pc", ((Number) p[5]).intValue())
                .setParameter("dc", ((Number) d[0]).intValue()).setParameter("udc", ((Number) d[1]).intValue())
                .setParameter("expected", d[2]).setParameter("counted", d[3])
                .executeUpdate();
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("thang", monthStart.toString().substring(0, 7));
        after.put("soPhieu", ((Number) p[5]).intValue());
        auditService.logHeThong(tenantId, "CashMonthSummary", id, "AUTO_MONTH_SUMMARY", null, after);
    }

    /* ════════════════════════ Helpers ════════════════════════ */

    ZoneId zoneOf(long tenantId, long branch) {
        Object tz = em.createNativeQuery("select timezone from branches where tenant_id = :t and id = :b")
                .setParameter("t", tenantId).setParameter("b", branch)
                .getResultList().stream().filter(java.util.Objects::nonNull).findFirst().orElse(null);
        try {
            return ZoneId.of(tz == null ? LeadFlow.MUI_GIO_MAC_DINH : tz.toString());
        } catch (Exception e) {
            return ZoneId.of(LeadFlow.MUI_GIO_MAC_DINH);
        }
    }

    private long nextId(String table) {
        return ((Number) em.createNativeQuery("select nextval(pg_get_serial_sequence('public." + table + "', 'id'))")
                .getSingleResult()).longValue();
    }

    static LocalDate toDate(Object v) {
        return v instanceof java.sql.Date sd ? sd.toLocalDate()
                : v instanceof LocalDate ld ? ld : LocalDate.parse(String.valueOf(v));
    }
}
