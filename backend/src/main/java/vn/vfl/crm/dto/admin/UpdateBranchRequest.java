package vn.vfl.crm.dto.admin;

import jakarta.validation.constraints.Size;
import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class UpdateBranchRequest {
    @Size(max = 150) private String name;
    private String address;
    @Size(max = 30) private String phone;
    @Size(max = 64) private String timezone;
    private Boolean isActive;
}
