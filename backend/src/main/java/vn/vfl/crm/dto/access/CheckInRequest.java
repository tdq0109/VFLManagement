package vn.vfl.crm.dto.access;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class CheckInRequest {
    @NotBlank private String tokenValue; // hashed token lookup
    @NotNull private Long branchId;
    @Size(max = 80) private String deviceCode;
}
