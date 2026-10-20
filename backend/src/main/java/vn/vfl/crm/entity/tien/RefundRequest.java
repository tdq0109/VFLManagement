package vn.vfl.crm.entity.tien;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * V35 — yêu cầu hoàn tiền (PAY-09; nguồn huỷ gói MEM-10/PTP-09, thu nhầm, trả thừa PAY-19).
 * Từ vựng trạng thái / lý do: xem {@code TuVungTien} và V35 mục 3.
 */
@Entity
@Table(name = "refund_requests")
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class RefundRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false)
    private Long tenantId;

    @Column(name = "branch_id", nullable = false)
    private Long branchId;

    @Column(name = "order_id", nullable = false)
    private Long orderId;

    @Column(name = "original_payment_id", nullable = false)
    private Long originalPaymentId;

    /** {@code huy_goi | thu_nham | tra_thua}. */
    @Column(name = "reason_code", nullable = false, length = 20)
    private String reasonCode;

    @Column(name = "membership_change_request_id")
    private Long membershipChangeRequestId;

    @Column(name = "membership_id")
    private Long membershipId;

    @Column(name = "amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal amount;

    /** {@code cash | bank_transfer | card | other} — ưu tiên phương thức gốc (PAY-09). */
    @Column(name = "method", nullable = false, length = 30)
    private String method;

    @Column(name = "reason", nullable = false, columnDefinition = "text")
    private String reason;

    /** {@code requested | chief_approved | approved | paid | rejected | cancelled}. */
    @Column(name = "status", nullable = false, length = 20)
    private String status;

    /** Số tiền &gt; ngưỡng RV-T26b lúc lập → cần thêm Ban điều hành. */
    @Column(name = "exec_required", nullable = false)
    private Boolean execRequired;

    @Column(name = "requested_by", nullable = false)
    private Long requestedBy;

    @Column(name = "requested_at", nullable = false)
    private OffsetDateTime requestedAt;

    @Column(name = "chief_approved_by")
    private Long chiefApprovedBy;

    @Column(name = "chief_approved_at")
    private OffsetDateTime chiefApprovedAt;

    @Column(name = "exec_approved_by")
    private Long execApprovedBy;

    @Column(name = "exec_approved_at")
    private OffsetDateTime execApprovedAt;

    @Column(name = "rejected_by")
    private Long rejectedBy;

    @Column(name = "rejected_at")
    private OffsetDateTime rejectedAt;

    @Column(name = "decision_note", columnDefinition = "text")
    private String decisionNote;

    @Column(name = "cancelled_at")
    private OffsetDateTime cancelledAt;

    @Column(name = "paid_by")
    private Long paidBy;

    @Column(name = "paid_at")
    private OffsetDateTime paidAt;

    /** Phiếu chi ({@code payments.direction = 'refund'}); null với {@code tra_thua}. */
    @Column(name = "refund_payment_id")
    private Long refundPaymentId;

    @Column(name = "cash_session_id")
    private Long cashSessionId;

    @Column(name = "payout_reference", length = 150)
    private String payoutReference;

    @Column(name = "payout_account", length = 200)
    private String payoutAccount;

    @Column(name = "customer_signature_ref", columnDefinition = "text")
    private String customerSignatureRef;

    @Column(name = "idempotency_key", length = 150)
    private String idempotencyKey;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = createdAt;
        if (requestedAt == null) requestedAt = createdAt;
        if (status == null) status = "requested";
        if (execRequired == null) execRequired = false;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
