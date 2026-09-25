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

        /* ----- Hồ sơ theo hợp đồng frontend vfl-web (lib/auth/types.ts) ----- */
        /** Họ tên nhân viên gắn với tài khoản (hoặc login nếu chưa gắn). */
        private String fullName;
        private String email;
        /** Mã vai trò FE: ctv | staff | coach | leader | accountant | manager | director | ceo */
        private String role;
        /** Các CLB người này được thao tác. */
        private List<LocationInfo> locations;
        /** true = toàn hệ thống (Admin/Giám đốc). */
        private Boolean allLocations;

        /* ----- Doanh nghiệp đang đăng nhập ----- */
        private String tenantName;
        /** Doanh nghiệp dùng thử (dải nhắc trên đầu màn). */
        private Boolean tenantTrial;
        /** Hạn dùng thử, ISO-8601; null = không giới hạn. */
        private String trialEndsAt;
        /** Quản trị nền tảng — thấy màn Quản trị doanh nghiệp. */
        private Boolean platformAdmin;
    }

    @Getter @Setter
    @NoArgsConstructor @AllArgsConstructor
    @Builder
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class LocationInfo {
        /** id chi nhánh dạng chuỗi — FE so sánh id như string. */
        private String id;
        private String name;
        private String shortName;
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
