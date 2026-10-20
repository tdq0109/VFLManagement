package vn.vfl.crm.entity.sales;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * V35 — yêu cầu duyệt giảm tay vượt hạn mức (ORD-01, RV-T25).
 * {@code requiredLevel}: L1 = Quản lý CLB (≤ 15%), L2 = Ban điều hành (&gt; 15%, ≤ trần 30%).
 * {@code status}: pending | approved | rejected | cancelled.
 */
@Entity
@Table(name = "discount_approval_requests")
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class DiscountApprovalRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false)
    private Long tenantId;

    @Column(name = "branch_id", nullable = false)
    private Long branchId;

    @Column(name = "order_id", nullable = false)
    private Long orderId;

    @Column(name = "contract_id")
    private Long contractId;

    /** Tổng giá niêm yết của đơn (mẫu số của tỷ lệ). */
    @Column(name = "base_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal baseAmount;

    @Column(name = "requested_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal requestedAmount;

    @Column(name = "requested_rate", nullable = false, precision = 7, scale = 4)
    private BigDecimal requestedRate;

    /** Khuyến mại + voucher đã áp trước giảm tay (để kiểm trần 30%). */
    @Column(name = "other_discount_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal otherDiscountAmount;

    @Column(name = "required_level", nullable = false, length = 2)
    private String requiredLevel;

    @Column(name = "reason", nullable = false, columnDefinition = "text")
    private String reason;

    @Column(name = "pricing_fingerprint", length = 128)
    private String pricingFingerprint;

    @Column(name = "status", nullable = false, length = 10)
    private String status;

    @Column(name = "requested_by", nullable = false)
    private Long requestedBy;

    @Column(name = "requested_at", nullable = false)
    private OffsetDateTime requestedAt;

    @Column(name = "decided_by")
    private Long decidedBy;

    @Column(name = "decided_at")
    private OffsetDateTime decidedAt;

    @Column(name = "decision_note", columnDefinition = "text")
    private String decisionNote;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = createdAt;
        if (requestedAt == null) requestedAt = createdAt;
        if (status == null) status = "pending";
        if (otherDiscountAmount == null) otherDiscountAmount = BigDecimal.ZERO;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
