package vn.vfl.crm.dto.membership;

import lombok.*;

import java.time.OffsetDateTime;

/**
 * A person entitled to use a package — contract schema {@code ParticipantResponse} (BE-07).
 *
 * <p>Read-only. There is deliberately no participant create/update/delete endpoint: changing
 * who holds a package is a <strong>transfer</strong>, which goes through the change-request
 * workflow (HV10) so it is reviewed and leaves a trail. A CRUD endpoint here would be a way
 * around that workflow.
 *
 * <p>{@code customerName} is masked for a caller without contact-read permission.
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ParticipantResponse {
    private String id;
    private String customerId;
    private String customerName;
    private Boolean isBearer;
    private OffsetDateTime validFrom;
    private OffsetDateTime validUntil;
    private String relationshipLabel;

    /** [BE-07] True when {@code customerName} is masked rather than the real name. */
    private Boolean contactMasked;
}
