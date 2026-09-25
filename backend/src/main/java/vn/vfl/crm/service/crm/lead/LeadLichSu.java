package vn.vfl.crm.service.crm.lead;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;
import vn.vfl.crm.dto.lead.LeadViews;
import vn.vfl.crm.entity.customer.Lead;
import vn.vfl.crm.entity.platform.AuditLog;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Lịch sử thay đổi từng ô hồ sơ của lead (theo CRM v14 "Lịch sử thay đổi").
 *
 * Mỗi lần lưu hồ sơ ghi MỘT dòng audit_logs: entity_type = {@value #ENTITY_TYPE},
 * entity_id = lead id, before_data = {truong: cũ}, after_data = {truong: mới}. Giá trị
 * là chữ đã đọc được (tên nguồn, tên CLB, "Nam", "12/05/1990"…) — không phải id — để
 * lịch sử vẫn đúng khi danh mục đổi tên hay bị xoá.
 *
 * Đổi bước, giao sale, hoạt động đã có trên dòng thời gian nên không ghi lại ở đây.
 */
@Component
public class LeadLichSu {

    public static final String ENTITY_TYPE = "LEAD_FIELD";
    private static final int TOI_DA_DONG = 500;

    @PersistenceContext
    private EntityManager em;

    private final ObjectMapper objectMapper;

    public LeadLichSu(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /** Ghi các ô đổi: khoá → [cũ, mới]. Không có gì đổi thì không ghi. */
    public void ghi(LeadActorResolver.Actor actor, Lead lead, String hanhDong, Map<String, String[]> doi) {
        if (doi == null || doi.isEmpty()) return;
        Map<String, String> truoc = new LinkedHashMap<>();
        Map<String, String> sau = new LinkedHashMap<>();
        doi.forEach((k, v) -> {
            truoc.put(k, v[0]);
            sau.put(k, v[1]);
        });
        em.persist(AuditLog.builder()
                .tenant(actor.tenant())
                .actorUser(actor.user())
                .branch(lead.getBranch())
                .entityType(ENTITY_TYPE)
                .entityId(lead.getId())
                .action(hanhDong)
                .beforeData(json(truoc))
                .afterData(json(sau))
                .occurredAt(LeadFlow.now())
                .build());
    }

    /** Mới nhất trước. Một lần lưu đổi nhiều ô → nhiều dòng cùng mốc. */
    public List<LeadViews.ThayDoiTruong> doc(Long tenantId, Long leadId) {
        List<AuditLog> rows = em.createQuery(
                        "select a from AuditLog a left join fetch a.actorUser u left join fetch u.employee "
                                + "where a.tenant.id = :t and a.entityType = :type and a.entityId = :id "
                                + "order by a.occurredAt desc, a.id desc", AuditLog.class)
                .setParameter("t", tenantId)
                .setParameter("type", ENTITY_TYPE)
                .setParameter("id", leadId)
                .setMaxResults(TOI_DA_DONG)
                .getResultList();
        List<LeadViews.ThayDoiTruong> out = new ArrayList<>();
        for (AuditLog a : rows) {
            Map<String, String> truoc = map(a.getBeforeData());
            Map<String, String> sau = map(a.getAfterData());
            String ai = a.getActorUser() == null ? null
                    : a.getActorUser().getEmployee() != null ? a.getActorUser().getEmployee().getFullName()
                    : a.getActorUser().getLogin();
            int i = 0;
            for (Map.Entry<String, String> e : sau.entrySet()) {
                out.add(new LeadViews.ThayDoiTruong(a.getId() + "-" + (i++), LeadFlow.iso(a.getOccurredAt()), ai,
                        e.getKey(), truoc.get(e.getKey()), e.getValue()));
            }
        }
        return out;
    }

    /** Thêm vào {@code doi} nếu hai giá trị (đã đọc được) khác nhau; chuỗi rỗng coi như trống. */
    public static void so(Map<String, String[]> doi, String truong, String cu, String moi) {
        String a = LeadFlow.trimToNull(cu);
        String b = LeadFlow.trimToNull(moi);
        if (!java.util.Objects.equals(a, b)) doi.put(truong, new String[]{a, b});
    }

    private String json(Map<String, String> m) {
        try {
            return objectMapper.writeValueAsString(m);
        } catch (Exception e) {
            throw new IllegalStateException("Không ghi được lịch sử thay đổi", e);
        }
    }

    private Map<String, String> map(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            Map<String, String> m = objectMapper.readValue(json, new TypeReference<LinkedHashMap<String, String>>() {});
            return m == null ? Map.of() : m;
        } catch (Exception e) {
            return Map.of();
        }
    }
}
