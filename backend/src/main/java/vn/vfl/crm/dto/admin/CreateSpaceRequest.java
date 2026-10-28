package vn.vfl.crm.dto.admin;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Min;
import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class CreateSpaceRequest {
    @NotNull private Long branchId;
    @NotBlank @Size(max = 30) private String code;
    @NotBlank @Size(max = 150) private String name;
    @Min(0) private Integer capacity;              // default 0
    private Boolean exclusiveBooking;              // default true
    private Boolean isActive;                      // default true
}
