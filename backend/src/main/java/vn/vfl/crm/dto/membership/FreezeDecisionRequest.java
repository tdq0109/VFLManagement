package vn.vfl.crm.dto.membership;

import jakarta.validation.constraints.Size;
import lombok.*;

import java.time.OffsetDateTime;

/**
 * Approve / reject / cancel a freeze — contract schema {@code FreezeDecisionRequest} (BE-08).
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class FreezeDecisionRequest {

    /** Required when rejecting or cancelling; recorded on the decision. */
    @Size(max = 500, message = "Lý do tối đa 500 ký tự")
    private String reason;

    /** The freeze's {@code updatedAt} as last read. A mismatch is 409 STALE_VERSION. */
    private OffsetDateTime expectedVersion;

    /** Stable across retries; used to make the compensating change idempotent. */
    @Size(max = 150, message = "idempotencyKey tối đa 150 ký tự")
    private String idempotencyKey;
}
