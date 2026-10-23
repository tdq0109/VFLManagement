package vn.vfl.crm.dto.membership;

import lombok.*;

import java.time.OffsetDateTime;

/**
 * Change request response — contract schema {@code ChangeRequestResponse}
 * (membership.openapi.yaml). Replaces direct serialization of
 * {@link vn.vfl.crm.entity.membership.MembershipChangeRequest}.
 * <p>
 * Whitelist: no tenant, no membership/customer/user object graphs, no raw
 * {@code proposal} JSONB, no {@code appliedChange}, no
 * {@code expectedMembershipUpdatedAt} (internal concurrency token).
 * <p>
 * {@code targetProductVersionId} is read from the typed proposal payload. Transfer participant
 * and fee fields are backed by dedicated database columns.
 * <p>
 * Nullable keys are always serialized (no NON_NULL) to match the locked fixture
 * {@code examples/change-request-response.json}.
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ChangeRequestResponse {
    private String id;
    private String membershipId;
    private String requestType;
    private String status;
    private String reason;
    private String requestedByName;
    private OffsetDateTime requestedAt;
    private OffsetDateTime effectiveAt;
    private OffsetDateTime proposedValidUntil;
    private String newCustomerId;
    private String oldParticipantId;
    private String targetProductVersionId;
    private java.math.BigDecimal transferFeeAmount;
    private String transferFeeReason;
    private String decidedByName;
    private OffsetDateTime decidedAt;
    private String decisionReason;
    private OffsetDateTime appliedAt;
    private OffsetDateTime updatedAt;
    private String idempotencyKey;

    /**
     * Đợt C (MEM-10 → PAY-09): đơn sinh ra gói và CLB bán của đơn — FE truyền thẳng cho
     * {@code YeuCauHoanForm} sau khi huỷ gói đã áp dụng. {@code locationId} là CLB kiểm quyền
     * {@code REFUND_REQUEST}.
     */
    private String orderId;
    private String locationId;
    /** cancellation: {@code khach | clb}; null với loại khác. */
    private String cancelInitiator;
    /** Gia hạn: lý do (den-bu | cham-soc | mua-them | khac) và số ngày kéo dài. */
    private String extensionReason;
    private Integer extensionDays;
    /** ORD-06: đơn phí của yêu cầu (chuyển nhượng / gia hạn có phí) — số còn phải thu. */
    private String feeOrderId;
    private String feeOrderNo;
    private java.math.BigDecimal feeTotal;
    private java.math.BigDecimal feeOutstanding;

    /**
     * [BE-09] What this caller may do with the request right now. Every {@code allowed:false}
     * carries a reason code. The backend rechecks on every command regardless.
     */
    private java.util.Map<String, EligibilityResponse.ActionAvailability> allowedActions;

    /**
     * [BE-09] Before/after preview of what applying the request would do. Money fields are
     * omitted entirely for a caller without finance-read permission — see the BE-09 handoff.
     */
    private Preview preview;

    /**
     * Read-only preview. Nothing here is applied: approving records a decision, and the
     * package is changed only by the apply step (HV10).
     */
    @Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
    public static class Preview {
        /** Package validity today. */
        private OffsetDateTime currentValidUntil;
        /** Package validity if the request were applied. Null when the type does not move it. */
        private OffsetDateTime proposedValidUntil;
        /** Participant today, for a transfer. */
        private String currentParticipantName;
        /** Participant after a transfer. */
        private String proposedParticipantName;
        /** Product today, for an upgrade. */
        private String currentProductName;
        /** Product after an upgrade. */
        private String proposedProductName;
        /**
         * Financial impact of applying. Omitted (null) without finance-read permission, and
         * null in every case until policy P05 defines the formulas.
         */
        private java.math.BigDecimal priceDifference;
        /** True when {@code priceDifference} was withheld rather than being genuinely absent. */
        private Boolean financeMasked;
        /** True when the impact cannot be computed because P05 is unresolved. */
        private Boolean impactPolicyBlocked;
    }
}
