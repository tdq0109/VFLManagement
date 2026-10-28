package vn.vfl.crm.dto.membership;

import lombok.*;

import java.time.OffsetDateTime;

/**
 * The result of starting a renewal (BE-10D).
 *
 * <p>Deliberately not a membership: at this point nothing has been granted. What exists is a
 * renewal opportunity and a draft order, and the caller is told what has to happen next.
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class RenewalResponse {

    private String sourceMembershipId;
    private String sourceMembershipNo;

    /** The renewal opportunity ({@code leads.opportunity_type = 'renewal'}). */
    private String leadId;

    /** The draft order. Confirming it and taking payment is the sales/finance flow's job. */
    private String orderId;
    private String orderStatus;

    /** When the new cycle would start under the configured rule; null for ON_ACTIVATION. */
    private OffsetDateTime projectedStartAt;
    private String startRule;

    /** True when an existing draft was returned instead of a second one being created. */
    private boolean reusedExistingDraft;

    private String nextStep;
}
