package vn.vfl.crm.service.hoivien;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import vn.vfl.crm.entity.customer.CustomerBranch;
import vn.vfl.crm.entity.customer.Member;
import vn.vfl.crm.exception.ResourceNotFoundException;
import vn.vfl.crm.repository.CustomerBranchRepository;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Branch scope for member profiles (BE-03).
 *
 * <p>Scope is <strong>not</strong> "home branch only". A member is in scope when the caller
 * holds the permission at the member's home branch <em>or</em> at any branch the customer has
 * an approved, non-archived relationship with in {@code customer_branches} — the business
 * relation the analysis approved, so a customer who trains at a second club is visible to
 * that club's staff without being reassigned.
 *
 * <p>Permission at branch A never grants access at branch B: a branch-scoped grant is checked
 * against the specific branch, and only a tenant-scoped grant covers every branch.
 *
 * <h2>Permission codes</h2>
 * BE-03 enforces {@code MEMBER_VIEW} (read) and {@code MEMBER_MANAGE} (write) because those
 * are the codes that actually exist in {@code permissions} today, which is what BE-01's
 * handoff directed HV03 to use. The finer catalog in membership-permissions.md
 * ({@code MEMBER_UPDATE}, {@code MEMBER_STATUS_CHANGE}, {@code MEMBER_CONTACT_READ}) is
 * unseeded and blocked on policy P06 — enforcing it now would deny every caller. See
 * docs/handoffs/BE-03.md for the swap required once P06 lands.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class MemberScopeResolver {

    /** Read a member profile. Seeded today. */
    public static final String PERM_VIEW = "MEMBER_VIEW";

    /** Edit a member profile, and — until P06 — change its status. Seeded today. */
    public static final String PERM_MANAGE = "MEMBER_MANAGE";

    private final PermissionEvaluator permissionEvaluator;
    private final CustomerBranchRepository customerBranchRepository;
    private final vn.vfl.crm.security.authorization.BranchGrantResolver branchGrants;

    /**
     * Branches where the principal holds {@code permissionCode}.
     *
     * @return empty Optional when the grant is tenant-wide (no branch filter applies);
     *         otherwise the exact branch ids, possibly an empty set meaning "no access".
     */
    /** @see vn.vfl.crm.security.authorization.BranchGrantResolver#grantedBranches */
    public Optional<Set<Long>> grantedBranches(TenantUserPrincipal principal, String permissionCode) {
        return branchGrants.grantedBranches(principal, permissionCode);
    }

    /** @see vn.vfl.crm.security.authorization.BranchGrantResolver#resolveListFilter */
    public Optional<Set<Long>> resolveListFilter(TenantUserPrincipal principal,
                                                 String permissionCode,
                                                 Long requestedBranchId) {
        return branchGrants.resolveListFilter(principal, permissionCode, requestedBranchId);
    }

    public void requireMemberInScope(TenantUserPrincipal principal, Member member,
                                     String permissionCode) {
        Optional<Set<Long>> granted = grantedBranches(principal, permissionCode);
        if (granted.isEmpty()) {
            return; // tenant-wide grant
        }
        Set<Long> allowed = granted.get();

        for (Long branchId : relatedBranchIds(member)) {
            if (allowed.contains(branchId)) {
                return;
            }
        }

        log.debug("Member {} outside scope for permission {} (allowed branches {})",
                member.getId(), permissionCode, allowed);
        throw new ResourceNotFoundException("Member", member.getId());
    }

    /**
     * Every branch the member is related to: the home branch plus each non-archived
     * {@code customer_branches} row.
     */
    public Set<Long> relatedBranchIds(Member member) {
        Set<Long> branchIds = new LinkedHashSet<>();
        if (member.getHomeBranch() != null) {
            branchIds.add(member.getHomeBranch().getId());
        }
        if (member.getCustomer() != null) {
            List<CustomerBranch> relations = customerBranchRepository
                    .findByTenantIdAndCustomerId(member.getTenant().getId(), member.getCustomer().getId());
            for (CustomerBranch relation : relations) {
                if (relation.getArchivedAt() == null && relation.getBranch() != null) {
                    branchIds.add(relation.getBranch().getId());
                }
            }
        }
        return branchIds;
    }

    /**
     * Assert the principal may write at this specific branch — used when a command moves a
     * member to a different home branch, where the target branch must also be in scope.
     */
    public void requireBranchInScope(TenantUserPrincipal principal, Long branchId,
                                     String permissionCode) {
        permissionEvaluator.requirePermission(principal, permissionCode, branchId);
    }
}
