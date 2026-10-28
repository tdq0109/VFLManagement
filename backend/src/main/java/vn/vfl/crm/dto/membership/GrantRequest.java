package vn.vfl.crm.dto.membership;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;

import java.util.List;

/**
 * Grant command for {@code POST /api/v1/membership-plans/grant} (BE-05).
 *
 * <p>Identity rules (membership-decisions.md § 10):
 * <ul>
 *   <li>The command takes a <strong>confirmed order item</strong>, never a member id — the
 *       member profile is an output of the grant, not an input.</li>
 *   <li>Participants are chosen from <strong>existing customers</strong>. The grant never
 *       creates a customer.</li>
 *   <li>The payer is the order's customer; the user of the package is the participant. They
 *       may differ, which is what {@code participants} is for. Left empty, the payer is
 *       taken to be the participant.</li>
 * </ul>
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class GrantRequest {

    @NotNull(message = "orderItemId là bắt buộc")
    private Long orderItemId;

    /**
     * Client-generated, stable across retries of the same intent
     * (version-idempotency-lock.md). The server never mints one per call.
     *
     * <p>Optional today: the durable idempotency record is the natural key
     * {@code (tenant_id, order_item_id, instance_no)}. See the BE-05 handoff for why a
     * dedicated key column is not yet available.
     */
    @Size(max = 150, message = "idempotencyKey tối đa 150 ký tự")
    private String idempotencyKey;

    /** Empty means "the payer is the participant". */
    @Valid
    private List<Participant> participants;

    @Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
    public static class Participant {

        /** Existing customer. Required unless {@code isBearer} is true. */
        private Long customerId;

        /**
         * Anonymous/transferable ticket: {@code customer_id} stays null
         * ({@code ck_membership_participants_1}). Refused while policy P03 is open.
         */
        private Boolean isBearer;

        @Size(max = 50, message = "relationshipLabel tối đa 50 ký tự")
        private String relationshipLabel;
    }
}
