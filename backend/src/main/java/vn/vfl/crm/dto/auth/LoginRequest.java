package vn.vfl.crm.dto.auth;

import jakarta.validation.constraints.NotBlank;
import lombok.*;

@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
public class LoginRequest {

    @NotBlank(message = "Login is required")
    private String login;

    @NotBlank(message = "Password is required")
    private String password;

    /**
     * Optional: if user belongs to multiple tenants, specify which one.
     * If null, defaults to the first matching tenant.
     */
    private Long tenantId;
}
