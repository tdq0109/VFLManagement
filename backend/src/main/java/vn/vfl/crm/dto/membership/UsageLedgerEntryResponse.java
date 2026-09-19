package vn.vfl.crm.dto.membership;

import lombok.*;

import java.time.OffsetDateTime;

/**
 * One append-only ledger row — contract schema {@code UsageLedgerEntry} (BE-07).
 *
 * <p>Rows are never updated or deleted. A correction is a new {@code reversal} or
 * {@code adjustment} row that points at what it corrects, so the history stays readable.
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class UsageLedgerEntryResponse {
    private String id;
    private String entitlementId;
    private String entryType;
    private Integer deltaUnits;
    private OffsetDateTime occurredAt;
    private String reason;
    private String createdByName;
    private String idempotencyKey;
    /** Set on a reversal: the entry being reversed. */
    private String reversesEntryId;
}
