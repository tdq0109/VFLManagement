package vn.vfl.crm.dto.membership;

import jakarta.validation.constraints.Size;
import lombok.*;

import java.time.OffsetDateTime;

/**
 * Approve / reject / cancel a change request — contract schema
 * {@code ChangeRequestDecisionCommand} (BE-09).
 *
 * <p>BE-00 registered the move of {@code reason} from a query parameter into the body as a
 * breaking change; this is it. A decision reason in a URL ends up in access logs and
 * browser history.
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ChangeRequestDecisionCommand {

    /** Required when rejecting ({@code ck_..._4} makes it NOT NULL for a rejected row). */
    @Size(max = 1000, message = "Lý do tối đa 1000 ký tự")
    private String reason;

    /** The request's {@code updatedAt} as last read. A mismatch is 409 STALE_VERSION. */
    private OffsetDateTime expectedVersion;
}
