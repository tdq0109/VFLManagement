package vn.vfl.crm.service.trial;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.entity.trial.TrialPass;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * JOB-14 — phần chạy theo lịch của vé trải nghiệm.
 *
 * <p>Tách khỏi {@link TrialPassService} vì chạy trên luồng scheduler KHÔNG có SecurityContext:
 * {@code TenantContextAspect} từ chối mọi {@code @Transactional} không có phiên, nên lớp này nằm
 * trong danh sách loại trừ của aspect (cùng cách {@code MembershipScheduleService}). Cách ly tenant
 * vẫn giữ: mỗi lệnh tự đặt {@code crm.tenant_id} từ {@code tenantId} được truyền vào, trước khi
 * chạm dữ liệu, và mọi truy vấn lọc theo tenant.
 */
@Service
public class TrialPassJobService {

    @PersistenceContext
    private EntityManager em;

    private void datTenant(Long tenantId) {
        em.createNativeQuery("select set_config('crm.tenant_id', :t, true)")
                .setParameter("t", String.valueOf(tenantId)).getSingleResult();
    }


    /** Vé quá hạn → Hết hạn. Trả về số vé đã đóng. Gọi trong phiên đã đặt {@code crm.tenant_id}. */
    @Transactional
    public int dongVeHetHan(Long tenantId) {
        datTenant(tenantId);
        return em.createNativeQuery("update trial_passes set status = 'expired', expired_at = now(), updated_at = now() "
                        + "where tenant_id = :t and status = 'active' and valid_to is not null and valid_to <= now()")
                .setParameter("t", tenantId).executeUpdate();
    }

    /**
     * Nhắc sale khi vé sắp hết (kế hoạch việc 24): còn ≤ 1 ngày, còn ≤ 1 buổi sau khi đã dùng, hoặc
     * vừa hết / dùng hết mà chưa nhắc. Tạo một việc của lead cho sale phụ trách — mỗi vé một lần.
     */
    @Transactional
    public int nhacSale(Long tenantId) {
        datTenant(tenantId);
        List<TrialPass> ves = em.createQuery("select t from TrialPass t where t.tenantId = :t "
                        + "and t.leadId is not null and t.reminderSentAt is null and ("
                        + "  (t.status = 'active' and t.validTo is not null and t.validTo <= :mai) "
                        + "  or (t.status = 'active' and t.unitsTotal is not null and t.unitsUsed > 0 "
                        + "      and t.unitsTotal - t.unitsUsed <= 1) "
                        + "  or t.status in ('used_up', 'expired'))", TrialPass.class)
                .setParameter("t", tenantId).setParameter("mai", OffsetDateTime.now().plusDays(1))
                .getResultList();
        OffsetDateTime now = OffsetDateTime.now();
        int n = 0;
        for (TrialPass ve : ves) {
            Object[] lead = (Object[]) em.createNativeQuery(
                            "select l.assigned_sale_id, l.stage, p.name from leads l, products p "
                            + "where l.tenant_id = :t and l.id = :l and p.id = :p")
                    .setParameter("t", tenantId).setParameter("l", ve.getLeadId()).setParameter("p", ve.getProductId())
                    .getResultStream().findFirst().orElse(null);
            ve.setReminderSentAt(now);
            if (lead == null || "won".equals(lead[1]) || "lost".equals(lead[1])) continue;
            String tinhTrang = switch (ve.getStatus()) {
                case "used_up" -> "đã dùng hết";
                case "expired" -> "đã hết hạn";
                default -> "sắp hết";
            };
            OffsetDateTime han = ve.getValidTo() != null && ve.getValidTo().isAfter(now) ? ve.getValidTo() : now.plusHours(4);
            em.createNativeQuery("insert into lead_tasks (tenant_id, lead_id, title, note, due_at, "
                            + "assigned_employee_id, status, created_by) values (:t, :l, :ti, :no, :due, :e, 'open', :u)")
                    .setParameter("t", tenantId).setParameter("l", ve.getLeadId())
                    .setParameter("ti", ("Vé trải nghiệm " + ve.getCode() + " " + tinhTrang + " — gọi tư vấn"))
                    .setParameter("no", "Loại vé: " + lead[2] + ". Việc tạo tự động bởi JOB-14.")
                    .setParameter("due", han)
                    .setParameter("e", lead[0])
                    .setParameter("u", ve.getIssuedBy())
                    .executeUpdate();
            n++;
        }
        em.flush();
        return n;
    }

}
