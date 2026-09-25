package vn.vfl.crm.dto.auth;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.NotBlank;
import lombok.*;

@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
public class LoginRequest {

    /** Tên đăng nhập hoặc email nhân viên (frontend vfl-web gửi key "email"). */
    @JsonAlias("email")
    @NotBlank(message = "Login is required")
    private String login;

    @NotBlank(message = "Password is required")
    private String password;

    /**
     * Optional: if user belongs to multiple tenants, specify which one.
     * If null, defaults to the first matching tenant.
     */
    private Long tenantId;

    /**
     * Tuỳ chọn: mã doanh nghiệp (tenants.code) — màn đăng nhập cho nhập khi cùng
     * một email có tài khoản ở nhiều doanh nghiệp (VD: dev và bản dùng thử).
     */
    private String tenantCode;
}
