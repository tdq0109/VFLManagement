package vn.vfl.crm.dto.membership;

import lombok.*;

import java.time.OffsetDateTime;

/**
 * Freeze response — contract schema {@code FreezeResponse} (membership.openapi.yaml).
 * Replaces direct serialization of
 * {@link vn.vfl.crm.entity.membership.MembershipFreeze}.
 * <p>
 * Whitelist: no tenant, no membership object, no requestedBy/approvedBy user graphs
 * (only the display name resolved inside the transaction).
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class MembershipFreezeResponse {
    private String id;
    private String membershipId;
    private OffsetDateTime startsAt;
    private OffsetDateTime endsAt;
    private String status;
    private String reason;
    private String requestedByName;
    private String approvedByName;
    private OffsetDateTime approvedAt;
    private OffsetDateTime createdAt;
}
