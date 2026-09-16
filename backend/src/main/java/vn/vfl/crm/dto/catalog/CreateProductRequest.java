package vn.vfl.crm.dto.catalog;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class CreateProductRequest {
    @NotNull private Long serviceTypeId;
    @NotBlank @Size(max = 20) private String code;
    @NotBlank @Size(max = 150) private String name;
    private String description;
    @NotBlank private String productType; // membership, day_pass, pt_package, retail, pool_pass
}
