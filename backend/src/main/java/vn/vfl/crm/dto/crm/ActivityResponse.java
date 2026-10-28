package vn.vfl.crm.dto.crm;

import lombok.*;
import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ActivityResponse {
    private Long id;
    private Long customerId;
    private String customerName;
    private Long leadId;
    private Long branchId;
    private String activityType;
    private String description;
    private String status;
    private Long assignedEmployeeId;
    private String assignedEmployeeName;
    private OffsetDateTime scheduledAt;
    private OffsetDateTime completedAt;
    private String outcome;
    private OffsetDateTime createdAt;
}
