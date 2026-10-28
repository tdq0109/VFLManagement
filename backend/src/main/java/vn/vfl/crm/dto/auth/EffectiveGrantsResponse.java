package vn.vfl.crm.dto.auth;

import lombok.*;

import java.util.List;
import java.util.Map;

/**
 * Response DTO for GET /api/v1/auth/me/grants.
 * Contains the full list of effective permission grants with provenance,
 * and a convenience map of branch → permission codes.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EffectiveGrantsResponse {

    /**
     * Full list of effective grants with provenance.
     */
    private List<GrantEntry> grants;

    /**
     * Per-branch permission summary.
     * Key: branch ID (string decimal). Value: sorted list of permission codes.
     * Tenant-level permissions appear in every branch.
     */
    private Map<String, List<String>> branchPermissions;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class GrantEntry {
        private String permission;
        private String scope;      // "TENANT", "BRANCH", "ASSIGNED"
        private String branchId;   // null for TENANT scope
        private String role;       // role code that provided this grant
    }
}
