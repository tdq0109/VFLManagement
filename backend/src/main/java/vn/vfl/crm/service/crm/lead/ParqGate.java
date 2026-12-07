package vn.vfl.crm.service.crm.lead;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;
import vn.vfl.crm.dto.lead.ParqViews;
import vn.vfl.crm.exception.ProblemException;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * The rule "no valid PAR-Q, no trial and nothing after it". Kept apart from {@link ParqService} so that
 * lead commands, lead queries and PT booking can use it without a dependency cycle.
 */
@Component
public class ParqGate {

    public static final String CODE_REQUIRED = "PARQ_REQUIRED";
    static final int VALID_MONTHS = 12;

    @PersistenceContext
    private EntityManager em;

    /** Latest form of the customer, or null when there is none. */
    public ParqViews.Summary summary(long tenantId, long customerId) {
        List<?> rows = em.createNativeQuery("""
                        select has_risk, confirmed_at from customer_parq_forms
                         where tenant_id = :t and customer_id = :c
                         order by confirmed_at desc, id desc limit 1
                        """)
                .setParameter("t", tenantId)
                .setParameter("c", customerId)
                .getResultList();
        if (rows.isEmpty()) return null;
        Object[] row = (Object[]) rows.getFirst();
        OffsetDateTime confirmedAt = toOffsetDateTime(row[1]);
        OffsetDateTime expiresAt = confirmedAt.plusMonths(VALID_MONTHS);
        return new ParqViews.Summary(expiresAt.isAfter(OffsetDateTime.now()), (Boolean) row[0],
                LeadFlow.iso(confirmedAt), LeadFlow.iso(expiresAt));
    }

    /** @throws ProblemException 409 {@value #CODE_REQUIRED} when the form is missing or expired. */
    public void requireValid(long tenantId, long customerId) {
        ParqViews.Summary latest = summary(tenantId, customerId);
        if (latest != null && latest.valid()) return;
        throw new ProblemException(409, latest == null
                ? "Khách chưa có phiếu PAR-Q. Mở lead của khách và làm PAR-Q trước khi tập thử hoặc đi tiếp."
                : "Phiếu PAR-Q của khách đã quá 12 tháng. Làm lại trước khi tập thử hoặc đi tiếp.",
                null, CODE_REQUIRED);
    }

    private static OffsetDateTime toOffsetDateTime(Object value) {
        if (value instanceof OffsetDateTime odt) return odt;
        Instant instant = value instanceof Instant i ? i : ((java.sql.Timestamp) value).toInstant();
        return instant.atZone(ZoneId.of(LeadFlow.MUI_GIO_MAC_DINH)).toOffsetDateTime();
    }
}
