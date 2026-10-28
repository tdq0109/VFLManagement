package vn.vfl.crm.dto.access;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;

/**
 * A scan at the gate (BE-11).
 *
 * <p>{@code tokenValue} is credential material: it is hashed for lookup and never logged,
 * never echoed back and never written to the attempt record.
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class CheckInRequest {

    @NotBlank(message = "tokenValue là bắt buộc")
    private String tokenValue;

    @NotNull(message = "branchId là bắt buộc")
    private Long branchId;

    @Size(max = 50, message = "deviceCode tối đa 50 ký tự")
    private String deviceCode;

    /**
     * Client-generated and stable for one scan, so a retried or double-fired scan resolves to
     * the same visit instead of a second one. The server never mints one per call — a fresh
     * UUID per attempt is what made every retry a new visit before BE-11.
     *
     * <p>Recommended: {@code checkin:{deviceCode}:{scanId}}.
     */
    @Size(max = 150, message = "idempotencyKey tối đa 150 ký tự")
    private String idempotencyKey;

    /**
     * Which package pays, when the member has several and policy requires an explicit choice.
     */
    private Long membershipId;
}
