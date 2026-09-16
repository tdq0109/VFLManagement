package vn.vfl.crm.dto.admin;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class CreateBranchRequest {
    @NotBlank @Size(max = 20) private String code;
    @NotBlank @Size(max = 150) private String name;
    @Size(max = 500) private String address;
    @Size(max = 30) private String phone;
    @Size(max = 64) private String timezone;
}
