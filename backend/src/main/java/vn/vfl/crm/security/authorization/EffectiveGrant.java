package vn.vfl.crm.security.authorization;

/**
 * An effective permission grant with full provenance.
 * Tracks which role at which scope/branch provided the permission,
 * enabling audit, debugging, and FE display of capability sources.
 *
 * @param permissionCode the permission code (e.g., "MEMBER_READ")
 * @param scopeLevel     TENANT, BRANCH, or ASSIGNED
 * @param branchId       the branch ID for BRANCH scope; null for TENANT scope
 * @param roleCode       the role code that provided this grant (e.g., "STAFF", "DIRECTOR")
 */
public record EffectiveGrant(
        String permissionCode,
        ScopeLevel scopeLevel,
        Long branchId,
        String roleCode
) {
    /**
     * Convenience: does this grant cover the given branch?
     */
    public boolean coversResource(Long resourceBranchId) {
        return switch (scopeLevel) {
            case TENANT -> true; // tenant-wide grant covers all branches
            case BRANCH -> branchId != null && branchId.equals(resourceBranchId);
            case ASSIGNED -> false; // assigned scope requires separate entity check
        };
    }
}
