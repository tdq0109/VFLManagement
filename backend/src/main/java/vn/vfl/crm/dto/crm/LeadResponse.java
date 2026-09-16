package vn.vfl.crm.dto.crm;

import lombok.*;
import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class LeadResponse {
    private Long id;
    private Long customerId;
    private String customerName;
    private Long branchId;
    private String branchName;
    private String stage;
    private String opportunityType;
    private Long assignedSaleId;
    private String assignedSaleName;
    private String lostReason;
    private OffsetDateTime wonAt;
    private OffsetDateTime closedAt;
    private OffsetDateTime nextFollowUpAt;
    private OffsetDateTime createdAt;
}
