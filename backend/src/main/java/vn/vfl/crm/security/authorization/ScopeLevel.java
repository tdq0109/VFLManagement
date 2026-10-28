package vn.vfl.crm.security.authorization;

/**
 * Scope level at which a permission grant applies.
 *
 * <ul>
 *   <li>{@link #TENANT} — granted via tenant_user_roles; effective at ALL branches of the tenant.</li>
 *   <li>{@link #BRANCH} — granted via user_branch_roles; effective only at that specific branch.</li>
 *   <li>{@link #ASSIGNED} — effective only for resources directly assigned to the user
 *       (e.g., via membership_staff_assignments, customer_care_assignments).</li>
 * </ul>
 *
 * Resolution priority: TENANT > BRANCH > ASSIGNED (broader scope subsumes narrower).
 */
public enum ScopeLevel {
    TENANT,
    BRANCH,
    ASSIGNED
}
