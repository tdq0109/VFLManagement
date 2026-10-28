package vn.vfl.crm.dto.access;

import lombok.*;

import java.time.OffsetDateTime;

/**
 * Active-visit response for {@code GET /api/v1/access/active-visits}.
 * Replaces direct serialization of {@link vn.vfl.crm.entity.access.AccessVisit}.
 * <p>
 * BE-00 left this endpoint without a response schema; BE-02 adds
 * {@code AccessVisitResponse} to membership.openapi.yaml (additive, no existing caller).
 * <p>
 * Whitelist: no tenant, no branch/customer/entitlement/token object graphs, no
 * checkin/checkout user graphs, no {@code idempotencyKey}.
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class AccessVisitResponse {
    private String id;
    private String participantId;
    private String branchId;
    private String entitlementId;
    private OffsetDateTime checkedInAt;
    private OffsetDateTime checkedOutAt;
}
