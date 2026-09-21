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
import vn.vfl.crm.service.auth.UserProfileService;

import java.util.Set;

/**
 * Người đang thao tác: tenant, user, nhân viên gắn với user và phạm vi CLB.
 * Gọi trong transaction để các tham chiếu {@link User}/{@link Tenant} là managed.
 */
@Component
public class LeadActorResolver {

    @PersistenceContext
    private EntityManager em;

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

        /** branchId null = lead chưa gắn CLB: ai trong tenant cũng thấy. */
        public boolean canSee(Long branchId) {
            return allLocations || branchId == null || branchIds.contains(branchId);
        }

        /** null = mọi CLB. */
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
        return new Actor(
                p.getActiveTenantId(),
                user.getId(),
                em.getReference(Tenant.class, p.getActiveTenantId()),
                user,
                emp,
                UserProfileService.isAllLocations(p.getRoles()),
                Set.copyOf(p.getBranchRoles().keySet()),
                name);
    }
}
