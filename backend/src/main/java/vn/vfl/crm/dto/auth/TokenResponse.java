package vn.vfl.crm.dto.auth;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.*;
import vn.vfl.crm.security.TenantUserPrincipal;

import java.util.List;
import java.util.Map;

@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class TokenResponse {

    private String accessToken;
    private String refreshToken;
    private String tokenType;
    private long expiresIn; // seconds
    private Long refreshExpiresIn; // seconds (FE expects this for refresh TTL)
    private UserInfo user;

    @Getter @Setter
    @NoArgsConstructor @AllArgsConstructor
    @Builder
    public static class UserInfo {
        private Long id;
        private String login;
        private Long activeTenantId;
        private String activeTenantCode;
        private List<TenantSummary> tenants;
        private List<String> roles;
        private List<String> permissions;
        private List<LocationSummary> locations;
        /**
         * Per-branch permission summary (added by BE-01).
         * Key: branch ID (string). Value: sorted list of permission codes.
         * Tenant-level permissions appear in every branch.
         * Null if not yet resolved (backward compatible with existing FE).
         */
        private Map<String, List<String>> branchPermissions;
    }

    @Getter @Setter
    @NoArgsConstructor @AllArgsConstructor
    @Builder
    public static class TenantSummary {
        private Long id;
        private String code;
        private String name;
    }

    @Getter @Setter
    @NoArgsConstructor @AllArgsConstructor
    @Builder
    public static class LocationSummary {
        private String id;
        private String name;
        private String shortName;
    }
}
