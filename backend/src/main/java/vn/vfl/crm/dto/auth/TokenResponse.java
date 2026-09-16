package vn.vfl.crm.dto.auth;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.*;
import vn.vfl.crm.security.TenantUserPrincipal;

import java.util.List;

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
    }

    @Getter @Setter
    @NoArgsConstructor @AllArgsConstructor
    @Builder
    public static class TenantSummary {
        private Long id;
        private String code;
        private String name;
    }
}
