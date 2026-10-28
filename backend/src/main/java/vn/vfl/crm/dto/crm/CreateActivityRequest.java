package vn.vfl.crm.dto.crm;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.*;
import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class CreateActivityRequest {
    @NotNull private Long branchId;
    private Long leadId; // nullable per CRM05
    @NotBlank private String activityType; // call, meeting, task, email
    private String description;
    private Long assignedEmployeeId;
    private OffsetDateTime scheduledAt;
}
