package vn.vfl.crm.service.crm.lead;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.EffectiveGrant;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.security.authorization.ScopeLevel;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Người đang thao tác: tenant, user, nhân viên gắn với user và phạm vi CLB.
 * Gọi trong transaction để các tham chiếu {@link User}/{@link Tenant} là managed.
 *
 * <h2>Phạm vi đến từ grant, không từ tên vai trò (INT-01.13)</h2>
 *
 * Bản trên nhánh {@code tdq0109} lấy phạm vi toàn tenant từ
 * {@code UserProfileService.isAllLocations(roles)}, tức là từ việc vai trò có tên
 * ADMIN / CEO / DIRECTOR hay không. Đó là role bypass: đổi tên vai trò là đổi quyền, và một
 * tài khoản DIRECTOR chưa được gán grant nào vẫn đọc được mọi CLB.
 *
 * <p>Ở đây phạm vi tenant chỉ có khi {@link PermissionEvaluator} thấy một grant THẬT ở
 * {@link ScopeLevel#TENANT} cho quyền của màn Lead. Vai trò vẫn còn trong principal, nhưng
 * chỉ để hiển thị.
 */
@Component
public class LeadActorResolver {

    /**
     * Quyền của màn Lead. Có bất kỳ mã nào ở phạm vi tenant thì thấy lead mọi CLB.
     *
     * <p>{@code CRM_READ} / {@code CRM_WRITE} là mã đã có trong catalog (V5). {@code LEAD_*}
     * là mã nhánh tdq0109 kiểm trong {@code @PreAuthorize} nhưng CHƯA có trong catalog nào —
     * liệt kê ở đây để khi mã được bổ sung thì phạm vi tự đúng, chứ không phải để tự cấp:
     * một mã không có trong bảng {@code permissions} thì không role nào giữ được, nên nó
     * không bao giờ làm điều kiện này thành true.
     */
    private static final Set<String> QUYEN_LEAD = Set.of(
            "CRM_READ", "CRM_WRITE", "LEAD_VIEW", "LEAD_CREATE", "LEAD_ASSIGN");

    @PersistenceContext
    private EntityManager em;

    private final PermissionEvaluator permissionEvaluator;

    public LeadActorResolver(PermissionEvaluator permissionEvaluator) {
        this.permissionEvaluator = permissionEvaluator;
    }

    public record Actor(
            Long tenantId,
            Long userId,
            Tenant tenant,
            User user,
            /* có thể null khi tài khoản chưa gắn nhân viên */
            Employee employee,
            boolean allLocations,
            Set<Long> branchIds,
            String displayName) {

        /**
         * Lead ở CLB này có nằm trong tầm với của người đang thao tác không.
         *
         * <p>{@code branchId == null} trả FALSE. Bản cũ trả true — "lead chưa gắn CLB thì ai
         * trong tenant cũng thấy" — biến một dữ liệu thiếu thành một quyền được cấp. Lead giờ
         * luôn có CLB (xem {@code LeadCommandService.taoLead}); nếu vẫn gặp null thì đó là dữ
         * liệu hỏng, và câu trả lời an toàn là không thấy.
         */
        public boolean canSee(Long branchId) {
            return allLocations || (branchId != null && branchIds.contains(branchId));
        }

        /** null = mọi CLB (chỉ khi có grant thật ở phạm vi tenant). */
        public Set<Long> branchScope() {
            return allLocations ? null : branchIds;
        }
    }

    public Actor current() {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        User user = em.createQuery(
                        "select u from User u left join fetch u.employee where u.id = :id and u.tenant.id = :t",
                        User.class)
                .setParameter("id", p.getUserId())
                .setParameter("t", p.getActiveTenantId())
                .getResultStream().findFirst()
                .orElseThrow(() -> new ProblemException(401, "Phiên đăng nhập không hợp lệ."));
        Employee emp = user.getEmployee();
        String name = emp != null ? emp.getFullName() : user.getLogin();

        List<EffectiveGrant> grants = permissionEvaluator.resolveEffectiveGrants(p);

        boolean tenantWide = grants.stream()
                .anyMatch(g -> g.scopeLevel() == ScopeLevel.TENANT
                        && QUYEN_LEAD.contains(g.permissionCode()));

        /* CLB với tới: các CLB có grant Lead ở phạm vi BRANCH. Lấy từ grant chứ không lấy
           nguyên keySet của branchRoles — có vai trò tại một CLB không đồng nghĩa có quyền
           làm việc với Lead tại CLB đó. */
        Set<Long> branchIds = new HashSet<>();
        for (EffectiveGrant g : grants) {
            if (g.scopeLevel() == ScopeLevel.BRANCH
                    && g.branchId() != null
                    && QUYEN_LEAD.contains(g.permissionCode())) {
                branchIds.add(g.branchId());
            }
        }

        return new Actor(
                p.getActiveTenantId(),
                user.getId(),
                em.getReference(Tenant.class, p.getActiveTenantId()),
                user,
                emp,
                tenantWide,
                Set.copyOf(branchIds),
                name);
    }
}
