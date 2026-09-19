package vn.vfl.crm.dto.membership;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;

import java.time.OffsetDateTime;

/**
 * Freeze submission — contract schema {@code FreezeRequest} (BE-08).
 *
 * <p>Submitting records a <strong>request</strong>. It does not freeze the package, does not
 * extend validity and does not close any right: those happen on approval, and only if policy
 * P04 says so.
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class FreezeRequest {

    @NotNull(message = "freezeFrom là bắt buộc")
    private OffsetDateTime freezeFrom;

    /** Exclusive end: {@code ck_membership_freezes_1} requires {@code ends_at > starts_at}. */
    @NotNull(message = "freezeTo là bắt buộc")
    private OffsetDateTime freezeTo;

    /** Required by the DB ({@code reason} is NOT NULL) and by the audit trail. */
    @jakarta.validation.constraints.NotBlank(message = "Lý do là bắt buộc")
    @Size(max = 500, message = "Lý do tối đa 500 ký tự")
    private String reason;

    /** Client-generated, stable across retries. The server never mints one per call. */
    @Size(max = 150, message = "idempotencyKey tối đa 150 ký tự")
    private String idempotencyKey;
}
