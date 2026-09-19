package vn.vfl.crm.dto.membership;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;

/**
 * Manual usage adjustment — contract schema {@code UsageAdjustmentRequest} (BE-07).
 *
 * <p>Appends one ledger row. It never edits or removes an existing row.
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class UsageAdjustmentRequest {

    @NotNull(message = "entitlementId là bắt buộc")
    private Long entitlementId;

    /** Non-zero; {@code ck_usage_ledger_1} forbids a zero delta. */
    @NotNull(message = "deltaUnits là bắt buộc")
    private Integer deltaUnits;

    /** Why. Required — an adjustment without a stated reason is not auditable. */
    @NotBlank(message = "Lý do là bắt buộc")
    @Size(max = 500, message = "Lý do tối đa 500 ký tự")
    private String reason;

    /** Client-generated and stable across retries; unique per tenant in the ledger. */
    @NotBlank(message = "idempotencyKey là bắt buộc")
    @Size(max = 150, message = "idempotencyKey tối đa 150 ký tự")
    private String idempotencyKey;

    /**
     * Where the correction comes from (a stock-take, a complaint ticket, a manager decision).
     * Stored alongside the reason so the trail points outside the system too.
     */
    @Size(max = 150, message = "source tối đa 150 ký tự")
    private String source;

    /** The entitlement's expected version, when the client wants an optimistic check. */
    private java.time.OffsetDateTime expectedVersion;

    /** Set to reverse a specific earlier entry rather than post a free-standing adjustment. */
    private Long reversesEntryId;
}
