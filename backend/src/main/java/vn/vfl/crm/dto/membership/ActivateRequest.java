package vn.vfl.crm.dto.membership;

import jakarta.validation.constraints.Size;
import lombok.*;

import java.time.OffsetDateTime;

/**
 * Activation command (BE-06).
 *
 * <p>All fields optional; the whole body may be omitted.
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ActivateRequest {

    /**
     * The membership's {@code updatedAt} as the client last read it. A mismatch is 409
     * {@code STALE_VERSION}. It is the record's own value — never {@code now()}.
     */
    private OffsetDateTime expectedVersion;

    /** Client-generated, stable across retries. The server never mints one per call. */
    @Size(max = 150, message = "idempotencyKey tối đa 150 ký tự")
    private String idempotencyKey;

    /**
     * Requested start of the validity window. Only honoured when policy P02 says
     * {@code startDateRule = REQUESTED_DATE}; otherwise supplying it is a field error rather
     * than being silently ignored.
     */
    private OffsetDateTime requestedStartAt;
}
