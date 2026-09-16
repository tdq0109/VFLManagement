package vn.vfl.crm.dto.crm;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class CreateLeadRequest {
    @NotNull private Long customerId;
    @NotNull private Long branchId;
    private Long sourceId;
    private Long sourceDetailId;
    private Long assignedSaleId;
    private Long interestedServiceId;
    @NotBlank private String opportunityType; // new_sale, renewal, upgrade
    private String notes;
}
