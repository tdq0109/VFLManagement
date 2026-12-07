package vn.vfl.crm.service.lichpt;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.common.Paged;
import vn.vfl.crm.dto.lichpt.PtReviewViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.service.crm.lead.LeadFlow;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

/**
 * Customer confirmation of a completed PT session, and the rating report. A confirmation is a record
 * only: it never changes the booking status or the usage ledger.
 *
 * <p>Who reads what: managers of a club see every review of that club; a coach sees only their own
 * averages, never a single rating or comment.
 */
@Service
public class PtReviewService {

    private static final int COMMENT_MAX_LENGTH = 1000;
    private static final int DEFAULT_RANGE_DAYS = 30;
    private static final ZoneId ZONE = ZoneId.of(LeadFlow.MUI_GIO_MAC_DINH);

    /** Reviews of completed sessions that started inside the range. */
    private static final String FROM_REVIEWS = """
              from pt_session_reviews r
              join bookings b on b.id = r.booking_id and b.status = 'completed'
              join sessions s on s.id = b.session_id
              join employees e on e.id = r.coach_id
              join customers c on c.id = r.customer_id
              join branches br on br.id = s.branch_id
             where r.tenant_id = :t and s.starts_at >= :from and s.starts_at < :to
               and (:coach = 0 or r.coach_id = :coach)
            """;

    @PersistenceContext
    private EntityManager em;

    private final LichPtService lichPt;

    public PtReviewService(LichPtService lichPt) {
        this.lichPt = lichPt;
    }

    /** Called for the signed-in member; {@code customerId} comes from their token, never from the request. */
    @Transactional
    public void confirm(long customerId, String bookingId, PtReviewViews.Confirm in) {
        long tenantId = TenantContext.getCurrentTenantId();
        long booking = LeadFlow.parseId(bookingId, "buổi PT");
        // Locks the booking so that two taps cannot both pass the "not yet confirmed" check.
        List<?> rows = em.createNativeQuery("""
                        select b.status, (select ss.employee_id from session_staff ss
                                           where ss.session_id = b.session_id order by ss.id limit 1)
                          from bookings b
                          join sessions s on s.id = b.session_id and s.session_kind = 'pt'
                         where b.tenant_id = :t and b.id = :b and b.customer_id = :c
                           for update of b
                        """)
                .setParameter("t", tenantId).setParameter("b", booking).setParameter("c", customerId)
                .getResultList();
        if (rows.isEmpty()) throw ProblemException.notFound("Không tìm thấy buổi PT.");
        Object[] row = (Object[]) rows.getFirst();
        if (!"completed".equals(row[0]) || row[1] == null) {
            throw ProblemException.conflict("Chỉ xác nhận được buổi đã ghi hoàn thành.");
        }
        Number confirmed = (Number) em.createNativeQuery(
                        "select count(*) from pt_session_reviews where tenant_id = :t and booking_id = :b")
                .setParameter("t", tenantId).setParameter("b", booking).getSingleResult();
        if (confirmed.longValue() > 0) throw ProblemException.conflict("Buổi này đã được xác nhận.");

        Integer sessionRating = in == null ? null : in.sessionRating();
        Integer coachRating = in == null ? null : in.coachRating();
        String comment = in == null ? null : LeadFlow.trimToNull(in.comment());
        ProblemException.Errors errors = new ProblemException.Errors();
        if (outOfRange(sessionRating)) errors.add("sessionRating", "Chấm từ 1 đến 5 sao.");
        if (outOfRange(coachRating)) errors.add("coachRating", "Chấm từ 1 đến 5 sao.");
        if (comment != null && comment.length() > COMMENT_MAX_LENGTH) {
            errors.add("comment", "Góp ý tối đa " + COMMENT_MAX_LENGTH + " ký tự.");
        }
        errors.throwIfAny("Đánh giá chưa hợp lệ.");

        // 0 / empty string stand for "not given": native queries here never bind null.
        em.createNativeQuery("""
                        insert into pt_session_reviews (tenant_id, booking_id, customer_id, coach_id,
                                                        session_rating, coach_rating, comment)
                        values (:t, :b, :c, :coach, nullif(:sr, 0), nullif(:cr, 0),
                                nullif(cast(:note as varchar), ''))
                        """)
                .setParameter("t", tenantId).setParameter("b", booking).setParameter("c", customerId)
                .setParameter("coach", ((Number) row[1]).longValue())
                .setParameter("sr", sessionRating == null ? 0 : sessionRating)
                .setParameter("cr", coachRating == null ? 0 : coachRating)
                .setParameter("note", comment == null ? "" : comment)
                .executeUpdate();
    }

    @Transactional(readOnly = true)
    public PtReviewViews.Report report(String locationId, String coachId, String from, String to,
                                       Integer page, Integer pageSize) {
        LichPtService.ReviewAccess access = lichPt.reviewAccess();
        LocalDate toDay = parseDay(to, "to", LocalDate.now(ZONE));
        LocalDate fromDay = parseDay(from, "from", toDay.minusDays(DEFAULT_RANGE_DAYS - 1));
        int size = Math.min(Math.max(pageSize == null ? 20 : pageSize, 1), 100);
        int number = Math.max(page == null ? 1 : page, 1);

        boolean manager = !access.managedBranchIds().isEmpty();
        Long location = LeadFlow.parseIdOrNull(locationId);
        Set<Long> branches = access.managedBranchIds();
        if (manager && location != null) {
            if (!branches.contains(location)) throw ProblemException.notFound("Không tìm thấy CLB.");
            branches = Set.of(location);
        }
        Long coach = manager ? LeadFlow.parseIdOrNull(coachId) : access.employeeId();
        Paged<PtReviewViews.Review> none = new Paged<>(List.of(), number, size, 0, 0);
        if (!manager && coach == null) return new PtReviewViews.Report(false, List.of(), none);

        // A coach's own averages cover every club; a manager is limited to the clubs they manage.
        String where = FROM_REVIEWS + (manager ? " and s.branch_id in (:branches)" : "");
        long coachFilter = coach == null ? 0L : coach;
        Query summary = em.createNativeQuery("select e.id, e.full_name, count(*), round(avg(r.session_rating), 1),"
                + " round(avg(r.coach_rating), 1)" + where + " group by e.id, e.full_name order by e.full_name, e.id");
        bind(summary, access.tenantId(), fromDay, toDay, coachFilter, manager ? branches : null);
        List<PtReviewViews.CoachSummary> coaches = ((List<?>) summary.getResultList()).stream()
                .map(o -> (Object[]) o)
                .map(r -> new PtReviewViews.CoachSummary(String.valueOf(((Number) r[0]).longValue()), (String) r[1],
                        ((Number) r[2]).longValue(), (BigDecimal) r[3], (BigDecimal) r[4]))
                .toList();
        if (!manager) return new PtReviewViews.Report(false, coaches, none);

        long total = coaches.stream().mapToLong(PtReviewViews.CoachSummary::confirmed).sum();
        Query list = em.createNativeQuery("select r.booking_id,"
                + " cast(floor(extract(epoch from s.starts_at) * 1000) as bigint), e.full_name, c.full_name, br.name,"
                + " r.session_rating, r.coach_rating, r.comment,"
                + " cast(floor(extract(epoch from r.confirmed_at) * 1000) as bigint)"
                + where + " order by r.confirmed_at desc, r.id desc limit :size offset :offset");
        bind(list, access.tenantId(), fromDay, toDay, coachFilter, branches);
        list.setParameter("size", size).setParameter("offset", (long) (number - 1) * size);
        List<PtReviewViews.Review> items = ((List<?>) list.getResultList()).stream()
                .map(o -> (Object[]) o)
                .map(r -> new PtReviewViews.Review(String.valueOf(((Number) r[0]).longValue()), iso(r[1]),
                        (String) r[2], (String) r[3], (String) r[4], integer(r[5]), integer(r[6]), (String) r[7],
                        iso(r[8])))
                .toList();
        return new PtReviewViews.Report(true, coaches,
                new Paged<>(items, number, size, total, (int) Math.ceil((double) total / size)));
    }

    private static void bind(Query q, long tenantId, LocalDate from, LocalDate to, long coach, Set<Long> branches) {
        q.setParameter("t", tenantId)
                .setParameter("from", from.atStartOfDay(ZONE).toOffsetDateTime())
                .setParameter("to", to.plusDays(1).atStartOfDay(ZONE).toOffsetDateTime())
                .setParameter("coach", coach);
        if (branches != null) q.setParameter("branches", branches);
    }

    private static boolean outOfRange(Integer rating) {
        return rating != null && (rating < 1 || rating > 5);
    }

    private static LocalDate parseDay(String value, String field, LocalDate fallback) {
        String text = LeadFlow.trimToNull(value);
        if (text == null) return fallback;
        try {
            return LocalDate.parse(text);
        } catch (java.time.format.DateTimeParseException e) {
            throw ProblemException.field(400, "Ngày không hợp lệ.", field, "Ngày không hợp lệ.");
        }
    }

    private static Integer integer(Object value) {
        return value == null ? null : ((Number) value).intValue();
    }

    private static String iso(Object epochMillis) {
        return java.time.Instant.ofEpochMilli(((Number) epochMillis).longValue())
                .atZone(ZONE).toOffsetDateTime().toString();
    }
}
