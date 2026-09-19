package vn.vfl.crm.dto.access;

import lombok.*;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Check-in result — contract schema {@code CheckInResponse}.
 *
 * <p>A refusal is a <strong>business outcome</strong>, not an HTTP error: the endpoint returns
 * 200 with {@code allowed = false} and a {@code reasonCode} the reception screen can branch on.
 * The gate operator needs to be told why, not handed a stack trace.
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class CheckInResponse {

    private boolean allowed;

    /** Stable code from {@code AccessReasonCode}. Branch on this, not on {@code reason}. */
    private String reasonCode;

    /** Human-readable, for the receptionist. */
    private String reason;

    private String visitId;
    private String participantId;
    private String membershipId;
    private String membershipNo;
    private String customerName;
    private OffsetDateTime checkedInAt;

    /** True when this scan resolved to a visit an earlier identical scan had already created. */
    private Boolean replay;

    /** Units taken for this entry; null when policy does not deduct on access. */
    private Integer unitsDeducted;

    /**
     * Populated with {@code MULTIPLE_PACKAGES}: the packages that could pay, so the operator
     * can re-scan naming one.
     */
    private List<String> candidateMembershipIds;
}
