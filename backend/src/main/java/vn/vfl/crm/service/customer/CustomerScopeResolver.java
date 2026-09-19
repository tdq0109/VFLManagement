package vn.vfl.crm.service.customer;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import vn.vfl.crm.exception.InsufficientScopeException;
import vn.vfl.crm.exception.ResourceNotFoundException;
import vn.vfl.crm.repository.CustomerBranchRepository;
import vn.vfl.crm.repository.CustomerCareAssignmentRepository;
import vn.vfl.crm.repository.UserRepository;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.BranchGrantResolver;

import java.time.OffsetDateTime;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;

/**
 * Who may see or change which customers.
 *
 * <p>Two independent dimensions, combined as a union:
 *
 * <ol>
 *   <li><b>Branch grant</b> — {@code CUSTOMER_READ} / {@code CUSTOMER_WRITE} held at a branch,
 *       or at TENANT scope for the whole tenant.</li>
 *   <li><b>Assignment</b> — {@code CUSTOMER_READ_ASSIGNED} / {@code CUSTOMER_WRITE_ASSIGNED},
 *       which reach only the customers currently assigned to the caller's employee record.</li>
 * </ol>
 *
 * <p>Nothing here asks what a user's <em>role</em> is called. The role→permission rows decide
 * which of the codes above a role holds, so "a coach only sees customers they work with" is a
 * configuration statement, not a branch in this class. In particular a role named ADMIN reaches
 * exactly what its rows grant and no more.
 *
 * <p>Out-of-scope single records are reported as {@link ResourceNotFoundException}, not as a
 * permission error: whether a given customer id exists is itself scoped information.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class CustomerScopeResolver {

    public static final String PERM_READ = "CUSTOMER_READ";
    public static final String PERM_WRITE = "CUSTOMER_WRITE";
    public static final String PERM_READ_ASSIGNED = "CUSTOMER_READ_ASSIGNED";
    public static final String PERM_WRITE_ASSIGNED = "CUSTOMER_WRITE_ASSIGNED";

    /**
     * Taking on a NEW customer, which is a different action from editing an existing one.
     *
     * <p>There is no assigned variant: at creation there is nothing to be assigned to, so such
     * a grant would carry no limit at all.
     */
    public static final String PERM_CREATE = "CUSTOMER_CREATE";

    /**
     * Minimal cross-branch existence check, for duplicate prevention only.
     *
     * <p>It answers "does someone in this tenant already match?" and must never be used to
     * return a customer record — reading one needs {@link #PERM_READ} at a branch in reach.
     */
    public static final String PERM_LOOKUP = "CUSTOMER_LOOKUP";

    private final BranchGrantResolver branchGrants;
    private final CustomerBranchRepository customerBranchRepository;
    private final CustomerCareAssignmentRepository assignmentRepository;
    private final UserRepository userRepository;

    // ═══════════════════════════════════════════════════════════════
    // Reach
    // ═══════════════════════════════════════════════════════════════

    public CustomerReach reachForRead(TenantUserPrincipal principal) {
        return reach(principal, PERM_READ, PERM_READ_ASSIGNED);
    }

    public CustomerReach reachForWrite(TenantUserPrincipal principal) {
        return reach(principal, PERM_WRITE, PERM_WRITE_ASSIGNED);
    }

    private CustomerReach reach(TenantUserPrincipal principal,
                                String branchPermission,
                                String assignedPermission) {
        Long tenantId = principal.getActiveTenantId();

        Optional<Set<Long>> granted = branchGrants.grantedBranches(principal, branchPermission);
        boolean tenantWide = granted.isEmpty();
        Set<Long> branchIds = granted.orElseGet(Set::of);

        Set<Long> assigned = Set.of();
        if (!tenantWide && branchGrants.holdsAnywhere(principal, assignedPermission)) {
            // Only pay for this query when an assigned-scope permission is actually held.
            assigned = employeeIdOf(principal)
                    .map(employeeId -> assignmentRepository.findAssignedCustomerIds(
                            tenantId, employeeId, OffsetDateTime.now()))
                    .orElseGet(Set::of);
        }

        return new CustomerReach(tenantWide, branchIds, assigned);
    }

    /**
     * Assignments belong to employees; a login that is not linked to an employee record reaches
     * no assigned customer. Failing that way round is the safe one.
     */
    private Optional<Long> employeeIdOf(TenantUserPrincipal principal) {
        return userRepository.findEmployeeIdByUserId(principal.getUserId());
    }

    // ═══════════════════════════════════════════════════════════════
    // Gates
    // ═══════════════════════════════════════════════════════════════

    /** Refuse outright when the caller reaches no customer at all. */
    public CustomerReach requireReadReach(TenantUserPrincipal principal) {
        CustomerReach reach = reachForRead(principal);
        if (reach.isNone()) {
            throw new InsufficientScopeException(PERM_READ, null);
        }
        return reach;
    }

    public CustomerReach requireWriteReach(TenantUserPrincipal principal) {
        CustomerReach reach = reachForWrite(principal);
        if (reach.isNone()) {
            throw new InsufficientScopeException(PERM_WRITE, null);
        }
        return reach;
    }

    /**
     * May this caller read or write this specific customer?
     *
     * @throws ResourceNotFoundException when out of reach — deliberately not a 403.
     */
    public void requireCustomerInReach(TenantUserPrincipal principal, Long customerId,
                                       CustomerReach reach, String permissionForLog) {
        if (reach.tenantWide()) {
            return;
        }
        if (reach.assignedCustomerIds().contains(customerId)) {
            return;
        }
        Long tenantId = principal.getActiveTenantId();
        for (Long branchId : relatedBranchIds(tenantId, customerId)) {
            if (reach.branchIds().contains(branchId)) {
                return;
            }
        }
        log.debug("Customer {} outside reach for {} (branches {}, assigned {})",
                customerId, permissionForLog, reach.branchIds(), reach.assignedCustomerIds().size());
        throw new ResourceNotFoundException("Customer", customerId);
    }

    /**
     * The branch a new customer is being taken on at.
     *
     * <p>Creating needs {@link #PERM_CREATE} <em>at that branch</em> — not merely somewhere,
     * and not the update permission. A salesperson may take on new people at their own club
     * while still only being able to edit the customers assigned to them.
     */
    public void requireCreateAtBranch(TenantUserPrincipal principal, Long branchId) {
        Optional<Set<Long>> granted = branchGrants.grantedBranches(principal, PERM_CREATE);
        if (granted.isEmpty()) {
            return; // granted at tenant scope
        }
        if (!granted.get().contains(branchId)) {
            throw new InsufficientScopeException(PERM_CREATE, branchId);
        }
    }

    public boolean canLookupAcrossBranches(TenantUserPrincipal principal) {
        return branchGrants.holdsAnywhere(principal, PERM_LOOKUP);
    }

    public boolean isAssignedToCaller(TenantUserPrincipal principal, Long customerId) {
        return employeeIdOf(principal)
                .map(employeeId -> assignmentRepository.isAssignedTo(
                        principal.getActiveTenantId(), customerId, employeeId, OffsetDateTime.now()))
                .orElse(false);
    }

    /** Active, non-archived branch relations of a customer. */
    public Set<Long> relatedBranchIds(Long tenantId, Long customerId) {
        Set<Long> branchIds = new LinkedHashSet<>();
        customerBranchRepository.findByTenantIdAndCustomerId(tenantId, customerId).stream()
                .filter(cb -> cb.getArchivedAt() == null && cb.getBranch() != null)
                .forEach(cb -> branchIds.add(cb.getBranch().getId()));
        return branchIds;
    }
}
