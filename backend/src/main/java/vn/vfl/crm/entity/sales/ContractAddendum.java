package vn.vfl.crm.entity.sales;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.tenant.Tenant;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * Phụ lục hợp đồng (bảng {@code contract_addenda}, V9 + V22): gia hạn hoặc chuyển nhượng.
 *
 * <p>Mỗi phụ lục sinh từ đúng một yêu cầu thay đổi gói và đi cùng vòng đời của nó:
 * {@code requested → approved → signed → completed}, hoặc {@code rejected} / {@code void}.
 * Khoá ngoại để dạng id (không map quan hệ): phụ lục đọc chứ không điều hướng qua chúng.
 */
@Entity
@Table(name = "contract_addenda")
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class ContractAddendum {

    public static final String GIA_HAN = "extension";
    public static final String CHUYEN_NHUONG = "transfer";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @Column(name = "addendum_no", nullable = false, length = 40)
    private String addendumNo;

    @Column(name = "addendum_type", nullable = false, length = 20)
    private String addendumType;

    @Column(name = "contract_id", nullable = false)
    private Long contractId;

    @Column(name = "membership_id", nullable = false)
    private Long membershipId;

    @Column(name = "change_request_id")
    private Long changeRequestId;

    @Column(name = "old_valid_until")
    private OffsetDateTime oldValidUntil;

    @Column(name = "new_valid_until")
    private OffsetDateTime newValidUntil;

    @Column(name = "transferor_customer_id")
    private Long transferorCustomerId;

    @Column(name = "transferee_customer_id")
    private Long transfereeCustomerId;

    @Column(name = "reason", nullable = false, columnDefinition = "text")
    private String reason;

    @Column(name = "fee_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal feeAmount;

    @Column(name = "fee_reason", columnDefinition = "text")
    private String feeReason;

    @Column(name = "fee_order_id")
    private Long feeOrderId;

    @Column(name = "workflow_status", nullable = false, length = 20)
    private String workflowStatus;

    @Column(name = "document_url", columnDefinition = "text")
    private String documentUrl;

    @Column(name = "content_hash", length = 64)
    private String contentHash;

    @Column(name = "terms_snapshot", columnDefinition = "text")
    private String termsSnapshot;

    @Column(name = "signature_mode", length = 20)
    private String signatureMode;

    @Column(name = "signature_ref", columnDefinition = "text")
    private String signatureRef;

    @Column(name = "signed_at")
    private OffsetDateTime signedAt;

    @Column(name = "requested_by")
    private Long requestedBy;

    @Column(name = "decided_by")
    private Long decidedBy;

    @Column(name = "decided_at")
    private OffsetDateTime decidedAt;

    @Column(name = "decision_reason", columnDefinition = "text")
    private String decisionReason;

    @Column(name = "completed_at")
    private OffsetDateTime completedAt;

    @Column(name = "created_by")
    private Long createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = createdAt;
        if (feeAmount == null) feeAmount = BigDecimal.ZERO;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
