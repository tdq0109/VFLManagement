package vn.vfl.crm.dto.membership;

import lombok.*;

import java.time.LocalTime;

/**
 * A benefit on a package plus its live balance — contract schema
 * {@code EntitlementResponse} (BE-07).
 *
 * <h2>Balance model</h2>
 * <ul>
 *   <li>{@code balanceUnits} = sum of every {@code usage_ledger} delta. The ledger is
 *       append-only, so the balance is always derived, never stored.</li>
 *   <li>{@code reservedUnits} = units held by bookings that are pending, confirmed or
 *       checked-in ({@code ck_bookings_3} guarantees anything else holds zero).</li>
 *   <li>{@code availableUnits} = {@code balanceUnits - reservedUnits} — what can still be
 *       spent right now.</li>
 *   <li>{@code usedUnits} = units already consumed (the negative deltas).</li>
 * </ul>
 * All four are null for an unlimited entitlement, where a count would be meaningless.
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class EntitlementResponse {
    private String id;
    private String participantId;
    private String serviceTypeName;
    private String usageKind;
    private Boolean isUnlimited;
    private Integer initialUnits;
    private Integer usedUnits;
    private Integer balanceUnits;
    private Integer reservedUnits;
    private Integer availableUnits;
    private Integer unitsPerUse;
    private Integer dailyLimit;
    private String allowedWeekdays;
    private LocalTime allowedStartTime;
    private LocalTime allowedEndTime;
}
