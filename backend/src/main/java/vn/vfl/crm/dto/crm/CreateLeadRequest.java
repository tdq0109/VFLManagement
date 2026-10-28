package vn.vfl.crm.dto.crm;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.*;

import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class CreateLeadRequest {
    @NotNull private Long customerId;
    @NotNull private Long branchId;
    private Long sourceId;
    private Long sourceDetailId;
    private Long assignedSaleId;
    private Long interestedServiceId;
    /** CHECK leads.opportunity_type: new_sale | upsell | renewal (renewal cần gói nguồn) */
    @NotBlank
    @Pattern(regexp = "new_sale|renewal", message = "opportunityType must be new_sale or renewal")
    private String opportunityType;
    /** leads.source_membership_id — gói nguồn, dùng cho cơ hội renewal. */
    private Long sourceMembershipId;
    /** leads.need_note — nhu cầu của khách (nhận cả key cũ "notes"). */
    @JsonAlias("notes")
    private String needNote;
    private OffsetDateTime nextFollowUpAt;
}
