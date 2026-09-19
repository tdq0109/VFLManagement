package vn.vfl.crm.security.authorization;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import vn.vfl.crm.exception.InsufficientScopeException;
import vn.vfl.crm.security.TenantUserPrincipal;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Which branches does this principal hold a given permission at?
 *
 * <p>Extracted from {@code MemberScopeResolver} so the member and customer modules share one
 * implementation. Two copies of branch-scope arithmetic is two places to fix when it is wrong,
 * and the second one is always the one that gets forgotten.
 *
 * <p>The return type carries the distinction that matters:
 * <ul>
 *   <li>{@code Optional.empty()} — granted at TENANT scope, so no branch filter applies.</li>
 *   <li>a non-empty set — granted only at those branches.</li>
 *   <li>an <em>empty</em> set — holds the permission nowhere. Callers must refuse rather than
 *       return an empty page, so "you may not look" stays distinguishable from "there is
 *       nothing here".</li>
 * </ul>
 *
 * <p>No role is special. A role called ADMIN reaches exactly what its role→permission rows say.
 */
@Component
@RequiredArgsConstructor
public class BranchGrantResolver {

    private final PermissionEvaluator permissionEvaluator;

    public Optional<Set<Long>> grantedBranches(TenantUserPrincipal principal, String permissionCode) {
        List<EffectiveGrant> grants = permissionEvaluator.resolveEffectiveGrants(principal);

        boolean tenantWide = grants.stream()
                .anyMatch(g -> g.permissionCode().equals(permissionCode)
                        && g.scopeLevel() == ScopeLevel.TENANT);
        if (tenantWide) {
            return Optional.empty();
        }

        Set<Long> branchIds = new LinkedHashSet<>();
        for (EffectiveGrant grant : grants) {
            if (grant.permissionCode().equals(permissionCode)
                    && grant.scopeLevel() == ScopeLevel.BRANCH
                    && grant.branchId() != null) {
                branchIds.add(grant.branchId());
            }
        }
        return Optional.of(branchIds);
    }

    /** True when the principal holds the permission anywhere at all. */
    public boolean holdsAnywhere(TenantUserPrincipal principal, String permissionCode) {
        Optional<Set<Long>> granted = grantedBranches(principal, permissionCode);
        return granted.isEmpty() || !granted.get().isEmpty();
    }

    /**
     * Branch filter for a list query.
     *
     * @param requestedBranchId the branch the caller asked to see, or null for "everything I may
     *                          see". Asking for a branch outside the grant is refused rather
     *                          than silently narrowed, so a filter can never widen access.
     */
    public Optional<Set<Long>> resolveListFilter(TenantUserPrincipal principal,
                                                 String permissionCode,
                                                 Long requestedBranchId) {
        Optional<Set<Long>> granted = grantedBranches(principal, permissionCode);

        if (requestedBranchId != null) {
            if (granted.isPresent() && !granted.get().contains(requestedBranchId)) {
                throw new InsufficientScopeException(permissionCode, requestedBranchId);
            }
            return Optional.of(Set.of(requestedBranchId));
        }

        if (granted.isPresent() && granted.get().isEmpty()) {
            throw new InsufficientScopeException(permissionCode, null);
        }
        return granted;
    }
}
