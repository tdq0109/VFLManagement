package vn.vfl.crm.dto.membership;

import lombok.*;

import java.util.List;

/**
 * Result of a grant (BE-05).
 *
 * <p>A grant can produce more than one package: an order item with {@code quantity = 3} is
 * three membership instances, {@code instance_no} 1..3, each its own package with its own
 * participant, entitlements and ledger. The single-object response BE-00 declared could only
 * show one of them, so the list is the payload. See the BE-05 handoff for the contract note.
 *
 * <p>{@code idempotentReplay} is true when the call created nothing and returned what a
 * previous identical call had already produced.
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class GrantResponse {

    private List<MembershipResponse> memberships;

    /** How many instances the order item calls for; equals {@code memberships.size()}. */
    private int instanceCount;

    private boolean idempotentReplay;
}
