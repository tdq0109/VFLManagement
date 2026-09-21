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
    private Long sourceId;
    private Long sourceDetailId;
    private Long interestedServiceId;
    private Long sourceMembershipId;
    private String needNote;
    private String lostReason;
    private Long wonOrderId;
    private Long wonPaymentId;
    private OffsetDateTime wonAt;
    private OffsetDateTime closedAt;
    private OffsetDateTime nextFollowUpAt;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
}
