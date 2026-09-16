package vn.vfl.crm.dto.admin;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class CreateSpaceRequest {
    @NotNull private Long branchId;
    @NotBlank @Size(max = 20) private String code;
    @NotBlank @Size(max = 100) private String name;
    private Integer capacity;
    private String spaceType;
}
