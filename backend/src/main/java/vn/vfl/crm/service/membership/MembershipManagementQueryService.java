package vn.vfl.crm.service.membership;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.membership.MembershipResponse;
import vn.vfl.crm.exception.InsufficientScopeException;
import vn.vfl.crm.repository.MembershipRepository;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.EffectiveGrant;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.security.authorization.ScopeLevel;

import java.time.OffsetDateTime;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;

/**
 * The lists a branch manager works from (BE-12): packages with nobody looking after them, and
 * packages about to expire.
 *
 * <h2>Scope is inside the query</h2>
 * Every list is restricted to the branches the caller may see, in the page query <em>and</em>
 * the count query. Filtering the page alone would still leak the total — "247 packages expiring"
 * tells you about clubs you cannot open. A caller with no grant anywhere is denied rather than
 * shown an empty list, so "no access" stays distinguishable from "nothing to do".
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class MembershipManagementQueryService {

    private static final String PERM_READ = "MEMBER_VIEW";

    private final MembershipRepository membershipRepository;
    private final PermissionEvaluator permissionEvaluator;
    private final MembershipDtoMapper mapper;

    /**
     * Active packages with no current holder of a role — nobody is looking after them.
     *
     * @param role {@code care_sale} or {@code trainer}
     */
    @Transactional(readOnly = true)
    public Page<MembershipResponse> unassigned(String role, Pageable pageable) {
        TenantUserPrincipal principal = requirePrincipal();
        Set<Long> branches = requireScopedBranches(principal);
        return membershipRepository
                .findUnassigned(principal.getActiveTenantId(), role, OffsetDateTime.now(),
                        branches, pageable)
                .map(mapper::toResponse);
    }

    /**
     * Active packages whose validity ends within {@code withinDays}.
     *
     * <p>Already-expired packages are excluded: this is a list of things to act on before they
     * lapse, not a list of what has already lapsed.
     */
    @Transactional(readOnly = true)
    public Page<MembershipResponse> expiringSoon(int withinDays, Pageable pageable) {
        TenantUserPrincipal principal = requirePrincipal();
        Set<Long> branches = requireScopedBranches(principal);
        OffsetDateTime now = OffsetDateTime.now();
        return membershipRepository
                .findExpiringBetween(principal.getActiveTenantId(), now,
                        now.plusDays(Math.max(1, withinDays)), branches, pageable)
                .map(mapper::toResponse);
    }

    /**
     * The branches this caller may read, or null for a tenant-wide grant.
     *
     * @throws InsufficientScopeException when the caller holds the permission nowhere
     */
    private Set<Long> requireScopedBranches(TenantUserPrincipal principal) {
        var grants = permissionEvaluator.resolveEffectiveGrants(principal);
        boolean tenantWide = grants.stream()
                .anyMatch(g -> g.permissionCode().equals(PERM_READ)
                        && g.scopeLevel() == ScopeLevel.TENANT);
        if (tenantWide) {
            return null;
        }
        Set<Long> branches = new LinkedHashSet<>();
        for (EffectiveGrant grant : grants) {
            if (grant.permissionCode().equals(PERM_READ)
                    && grant.scopeLevel() == ScopeLevel.BRANCH
                    && grant.branchId() != null) {
                branches.add(grant.branchId());
            }
        }
        if (branches.isEmpty()) {
            throw new InsufficientScopeException(PERM_READ, null);
        }
        return branches;
    }

    private static TenantUserPrincipal requirePrincipal() {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        if (principal == null) {
            throw new IllegalStateException("No authenticated principal in context");
        }
        return principal;
    }
}
