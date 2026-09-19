package vn.vfl.crm.service.customer;

import java.util.Set;

/**
 * How far a principal can see (or write) into the customer list, for one action.
 *
 * <p>Three reaches, and a caller may hold more than one at once — a staff member assigned to a
 * customer at branch B while also holding a branch grant at branch A reaches both. So this is a
 * union, not a ladder:
 *
 * <ul>
 *   <li>{@code tenantWide} — granted at TENANT scope; every customer in the tenant.</li>
 *   <li>{@code branchIds} — every customer related to one of these branches.</li>
 *   <li>{@code assignedCustomerIds} — these specific customers, wherever they are, because
 *       they are currently assigned to this user's employee record.</li>
 * </ul>
 *
 * <p>{@link #isNone()} means the principal reaches nothing, which callers must turn into a
 * refusal rather than an empty page: "you may not look" and "there is nothing here" have to
 * stay distinguishable, or the absence of data becomes a way to probe for it.
 */
public record CustomerReach(boolean tenantWide,
                            Set<Long> branchIds,
                            Set<Long> assignedCustomerIds) {

    public static CustomerReach none() {
        return new CustomerReach(false, Set.of(), Set.of());
    }

    public boolean isNone() {
        return !tenantWide && branchIds.isEmpty() && assignedCustomerIds.isEmpty();
    }

    /**
     * Sentinel-padded copy of {@code branchIds} for use with SQL {@code IN}.
     *
     * <p>{@code IN ()} is not valid SQL and an empty binding behaves differently across
     * dialects, so an empty set becomes {@code {-1}} — an id no row can have.
     */
    public Set<Long> branchIdsForQuery() {
        return branchIds.isEmpty() ? Set.of(-1L) : branchIds;
    }

    public Set<Long> assignedIdsForQuery() {
        return assignedCustomerIds.isEmpty() ? Set.of(-1L) : assignedCustomerIds;
    }
}
