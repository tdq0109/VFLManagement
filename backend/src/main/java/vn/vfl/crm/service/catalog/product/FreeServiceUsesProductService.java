package vn.vfl.crm.service.catalog.product;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.product.FreeServiceUsesViews;
import vn.vfl.crm.exception.FieldValidationException;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.membership.FreeServiceUses;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Per-product free uses of transfer / upgrade / freeze; empty = the company setting (Cài đặt gói). */
@Service
@RequiredArgsConstructor
public class FreeServiceUsesProductService {

    private static final String WRITE = "hasAnyRole('ADMIN','DIRECTOR','MANAGER') or hasAuthority('PRODUCT_MANAGE')";

    @PersistenceContext
    private EntityManager em;

    private final FreeServiceUses freeUses;
    private final AuditService auditService;

    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public FreeServiceUsesViews.View get(String productId) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Object[] r = row(tenantId, id(productId));
        var c = freeUses.company(tenantId);
        return new FreeServiceUsesViews.View(productId,
                "membership".equals(r[0]) || "pt_package".equals(r[0]),
                new FreeServiceUsesViews.Input(num(r[1]), num(r[2]), num(r[3])),
                new FreeServiceUsesViews.Input(c.transfer(), c.upgrade(), c.freeze()));
    }

    @Transactional
    @PreAuthorize(WRITE)
    public FreeServiceUsesViews.View set(String productId, FreeServiceUsesViews.Input in) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Long id = id(productId);
        Object[] r = row(tenantId, id);
        if (!"membership".equals(r[0]) && !"pt_package".equals(r[0])) {
            throw new ProblemException(409, "Chỉ gói hội viên và gói PT có lượt miễn phí chuyển nhượng / nâng cấp /"
                    + " bảo lưu.", null, "FREE_USES_NOT_APPLICABLE");
        }
        var input = in == null ? new FreeServiceUsesViews.Input(null, null, null) : in;
        FieldValidationException errors = null;
        for (var e : Map.of("transfer", input.transfer() == null ? 0 : input.transfer(),
                "upgrade", input.upgrade() == null ? 0 : input.upgrade(),
                "freeze", input.freeze() == null ? 0 : input.freeze()).entrySet()) {
            if (e.getValue() < 0 || e.getValue() > FreeServiceUses.MAX_USES) {
                errors = errors == null ? new FieldValidationException(e.getKey(), "Từ 0 đến 99 lần, để trống = theo"
                        + " cài đặt công ty.") : errors.add(e.getKey(), "Từ 0 đến 99 lần, để trống = theo cài đặt công ty.");
            }
        }
        if (errors != null) throw errors;
        em.createNativeQuery("update products set free_transfer_uses = :tr, free_upgrade_uses = :up,"
                        + " free_freeze_uses = :fr, updated_at = now() where tenant_id = :t and id = :id")
                .setParameter("tr", input.transfer()).setParameter("up", input.upgrade())
                .setParameter("fr", input.freeze()).setParameter("t", tenantId).setParameter("id", id)
                .executeUpdate();
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("transfer", num(r[1]));
        before.put("upgrade", num(r[2]));
        before.put("freeze", num(r[3]));
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("transfer", input.transfer());
        after.put("upgrade", input.upgrade());
        after.put("freeze", input.freeze());
        auditService.log("Product", id, "UPDATE_FREE_SERVICE_USES", before, after, null);
        return get(productId);
    }

    private Object[] row(Long tenantId, Long id) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("select product_type, free_transfer_uses, free_upgrade_uses,"
                        + " free_freeze_uses from products where tenant_id = :t and id = :id")
                .setParameter("t", tenantId).setParameter("id", id).getResultList();
        if (rows.isEmpty()) throw ProblemException.notFound("Không thấy sản phẩm.");
        return rows.get(0);
    }

    private static Long id(String productId) {
        try {
            return Long.valueOf(productId.trim());
        } catch (RuntimeException e) {
            throw ProblemException.notFound("Không thấy sản phẩm.");
        }
    }

    private static Integer num(Object o) {
        return o == null ? null : ((Number) o).intValue();
    }
}
