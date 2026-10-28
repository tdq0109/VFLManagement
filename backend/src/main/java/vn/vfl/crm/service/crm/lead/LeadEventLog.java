package vn.vfl.crm.service.crm.lead;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;
import vn.vfl.crm.entity.customer.Lead;
import vn.vfl.crm.entity.platform.AuditLog;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Nhật ký sự kiện của lead ngoài lead_stage_history / lead_activities /
 * lead_owner_history (đặt hẹn, đến CLB, tập thử, gắn hợp đồng, đổ MBS, sửa hồ sơ).
 *
 * Lưu vào audit_logs với entity_type = {@value #ENTITY_TYPE}, entity_id = lead id,
 * action = khoá i18n, after_data = {loai, moTaKhoa, moTaThamSo, noiDung}.
 */
@Component
public class LeadEventLog {

    public static final String ENTITY_TYPE = "LEAD_EVENT";

    @PersistenceContext
    private EntityManager em;

    private final ObjectMapper objectMapper;

    public LeadEventLog(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public record Event(Long id, String loai, String moTaKhoa, Map<String, Object> moTaThamSo,
                        String noiDung, java.time.OffsetDateTime luc, Long actorUserId) {}

    public void write(LeadActorResolver.Actor actor, Lead lead, String loai, String moTaKhoa,
                      Map<String, Object> thamSo, String noiDung) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("loai", loai);
        data.put("moTaKhoa", moTaKhoa);
        if (thamSo != null && !thamSo.isEmpty()) data.put("moTaThamSo", thamSo);
        if (noiDung != null) data.put("noiDung", noiDung);

        AuditLog entry = AuditLog.builder()
                .tenant(actor.tenant())
                .actorUser(actor.user())
                .branch(lead.getBranch())
                .entityType(ENTITY_TYPE)
                .entityId(lead.getId())
                .action(moTaKhoa != null ? moTaKhoa : loai)
                .afterData(toJson(data))
                .occurredAt(LeadFlow.now())
                .build();
        em.persist(entry);
    }

    public List<Event> read(Long tenantId, Long leadId) {
        List<AuditLog> rows = em.createQuery(
                        "select a from AuditLog a where a.tenant.id = :t and a.entityType = :type "
                                + "and a.entityId = :id order by a.occurredAt, a.id", AuditLog.class)
                .setParameter("t", tenantId)
                .setParameter("type", ENTITY_TYPE)
                .setParameter("id", leadId)
                .getResultList();
        return rows.stream().map(this::toEvent).toList();
    }

    private Event toEvent(AuditLog a) {
        Map<String, Object> data = fromJson(a.getAfterData());
        @SuppressWarnings("unchecked")
        Map<String, Object> thamSo = data.get("moTaThamSo") instanceof Map<?, ?> m
                ? (Map<String, Object>) m : null;
        return new Event(
                a.getId(),
                String.valueOf(data.getOrDefault("loai", "ho-so")),
                (String) data.get("moTaKhoa"),
                thamSo,
                (String) data.get("noiDung"),
                a.getOccurredAt(),
                a.getActorUser() != null ? a.getActorUser().getId() : null);
    }

    private String toJson(Map<String, Object> data) {
        try {
            return objectMapper.writeValueAsString(data);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Không ghi được nhật ký lead", e);
        }
    }

    private Map<String, Object> fromJson(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (JsonProcessingException e) {
            return Map.of();
        }
    }
}
