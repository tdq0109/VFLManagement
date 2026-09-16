package vn.vfl.crm.dto.admin;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class CreateRoleRequest {
    @NotBlank @Size(max = 30) private String code;
    @NotBlank @Size(max = 100) private String name;
}
