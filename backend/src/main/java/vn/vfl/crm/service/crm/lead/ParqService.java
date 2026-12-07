package vn.vfl.crm.service.crm.lead;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.dto.lead.LeadViews;
import vn.vfl.crm.dto.lead.ParqViews;
import vn.vfl.crm.entity.customer.Lead;
import vn.vfl.crm.exception.ProblemException;

import java.util.List;
import java.util.Map;

/** Reads and records the PAR-Q form from the lead screen. Every confirmation is a new, immutable row. */
@Service
public class ParqService {

    static final int QUESTION_COUNT = 7;
    private static final String SIGNATURE_PREFIX = "data:image/png;base64,";
    /** Same limit as the signature pad on the screen. */
    private static final int SIGNATURE_MAX_LENGTH = 512 * 1024;

    @PersistenceContext
    private EntityManager em;

    private final LeadActorResolver actors;
    private final LeadQueryService query;
    private final LeadEventLog events;
    private final ParqGate gate;

    public ParqService(LeadActorResolver actors, LeadQueryService query, LeadEventLog events, ParqGate gate) {
        this.actors = actors;
        this.query = query;
        this.events = events;
        this.gate = gate;
    }

    @Transactional(readOnly = true)
    @PreAuthorize(LeadQueryService.READ)
    public ParqViews.Form get(String leadId) {
        LeadActorResolver.Actor actor = actors.current();
        long customerId = query.loadLead(actor, leadId).getCustomer().getId();
        ParqViews.Summary summary = gate.summary(actor.tenantId(), customerId);
        if (summary == null) return new ParqViews.Form(null, null, null, null);
        Object[] row = (Object[]) em.createNativeQuery("""
                        select f.answers, f.signature, coalesce(e.full_name, u.login) from customer_parq_forms f
                          left join users u on u.id = f.recorded_by
                          left join employees e on e.id = u.employee_id
                         where f.tenant_id = :t and f.customer_id = :c
                         order by f.confirmed_at desc, f.id desc limit 1
                        """)
                .setParameter("t", actor.tenantId())
                .setParameter("c", customerId)
                .getSingleResult();
        List<Boolean> answers = ((String) row[0]).chars().mapToObj(c -> c == '1').toList();
        return new ParqViews.Form(summary, answers, (String) row[1], (String) row[2]);
    }

    @Transactional
    @PreAuthorize(LeadCommandService.WRITE)
    public LeadViews.LeadChiTiet confirm(String leadId, ParqViews.Confirm in) {
        LeadActorResolver.Actor actor = actors.current();
        Lead lead = query.loadLead(actor, leadId);
        List<Boolean> answers = in == null ? null : in.answers();
        boolean complete = answers != null && answers.size() == QUESTION_COUNT
                && answers.stream().allMatch(a -> a != null);
        boolean hasRisk = complete && answers.contains(Boolean.TRUE);
        String signature = in == null ? null : LeadFlow.trimToNull(in.signature());

        ProblemException.Errors errors = new ProblemException.Errors();
        if (!complete) errors.add("answers", "Trả lời đủ 7 câu hỏi.");
        if (hasRisk && !Boolean.TRUE.equals(in.riskAcknowledged())) {
            errors.add("riskAcknowledged", "Có câu trả lời \"Có\": khách cần cam kết trước khi tập.");
        }
        if (in == null || !Boolean.TRUE.equals(in.confirmed())) {
            errors.add("confirmed", "Khách cần xác nhận thông tin đã khai.");
        }
        if (signature == null || !signature.startsWith(SIGNATURE_PREFIX)
                || signature.length() <= SIGNATURE_PREFIX.length()) {
            errors.add("signature", "Khách chưa ký.");
        } else if (signature.length() > SIGNATURE_MAX_LENGTH) {
            errors.add("signature", "Ảnh chữ ký quá lớn.");
        }
        errors.throwIfAny("Phiếu PAR-Q chưa hợp lệ.");

        StringBuilder bits = new StringBuilder(QUESTION_COUNT);
        answers.forEach(a -> bits.append(a ? '1' : '0'));
        em.createNativeQuery("""
                        insert into customer_parq_forms (tenant_id, customer_id, lead_id, answers,
                                                         risk_acknowledged, signature, recorded_by)
                        values (:t, :c, :l, :a, :r, :s, :u)
                        """)
                .setParameter("t", actor.tenantId())
                .setParameter("c", lead.getCustomer().getId())
                .setParameter("l", lead.getId())
                .setParameter("a", bits.toString())
                .setParameter("r", hasRisk)
                .setParameter("s", signature)
                .setParameter("u", actor.userId())
                .executeUpdate();
        // The timeline records that a form was signed, never the health answers.
        events.write(actor, lead, "ho-so", "lead.sk.parq", Map.of(), null);
        lead.setUpdatedAt(LeadFlow.now());

        Long id = lead.getId();
        em.flush();
        em.clear();
        return query.chiTiet(actor, id);
    }
}
