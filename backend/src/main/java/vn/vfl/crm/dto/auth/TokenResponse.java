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
        /** CLB người dùng thao tác được. Dùng chung cho AuthController và UserProfileService. */
        private List<LocationSummary> locations;

        /**
         * Per-branch permission summary (added by BE-01).
         * Key: branch ID (string). Value: sorted list of permission codes.
         * Tenant-level permissions appear in every branch.
         * Null if not yet resolved (backward compatible with existing FE).
         */
        private Map<String, List<String>> branchPermissions;

        /* ----- Hồ sơ theo hợp đồng frontend vfl-web (lib/auth/types.ts) — nhánh tdq0109 ----- */

        /** Họ tên nhân viên gắn với tài khoản (hoặc login nếu chưa gắn). */
        private String fullName;
        /**
         * id NHÂN VIÊN gắn với tài khoản (null nếu chưa gắn). Khác {@code id} (id tài khoản):
         * lead gắn theo leads.assigned_sale_id = employees.id, nên lọc "lead của tôi" phải dùng số này.
         */
        private String employeeId;
        private String email;

        /**
         * Mã vai trò dùng để nhóm hiển thị ở FE: ctv | staff | coach | leader | accountant |
         * manager | director | ceo.
         *
         * <p>Nhãn hiển thị, KHÔNG phải nguồn quyền. Quyền đến từ {@code permissions} và
         * {@code branchPermissions}; FE không được suy quyền từ trường này.
         */
        private String role;

        /**
         * true = tài khoản có vai trò gán ở cấp tenant nên nhìn thấy mọi CLB trong danh sách.
         *
         * <p>Cũng chỉ là gợi ý hiển thị: mọi mutation vẫn do BE kiểm theo grant tại từng CLB.
         */
        private Boolean allLocations;

        /** V54 — đường dẫn màn (href menu) ẩn với người này, gộp từ các vai trò (màn Vai trò &amp; quyền). */
        private List<String> anManHinh;
        /** V54 — màn mở ra khi đăng nhập / vào '/'; null = màn đầu tiên trên menu. */
        private String manMoDau;
        /** V87: club id when this is the club's shared desk account; null for personal accounts. */
        private String deskLocationId;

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
    public static class TenantSummary {
        private Long id;
        private String code;
        private String name;
    }

    @Getter @Setter
    @NoArgsConstructor @AllArgsConstructor
    @Builder
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class LocationSummary {
        private String id;
        private String name;
        private String shortName;
        /** Tài khoản nhận chuyển khoản; null khi CLB chưa cấu hình đủ. */
        private ReceivingAccount taiKhoanNhanTien;
    }

    /** Hình dạng khớp {@code TaiKhoanNhanTien} của frontend. */
    @Getter @Setter
    @NoArgsConstructor @AllArgsConstructor
    @Builder
    public static class ReceivingAccount {
        private String bin;
        private String soTaiKhoan;
        private String tenChuTaiKhoan;
    }
}
