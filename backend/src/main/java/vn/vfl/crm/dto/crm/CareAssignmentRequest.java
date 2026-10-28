package vn.vfl.crm.dto.crm;

import jakarta.validation.constraints.NotNull;
import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class CareAssignmentRequest {
    @NotNull private Long branchId;
    @NotNull private Long employeeId;
    private String reason;
}
