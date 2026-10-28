package vn.vfl.crm.entity.tien;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * V35 — biên nhận thu tiền (PAY-08). Một khoản thu đã xác nhận ↔ một biên nhận.
 * Số: BN-&lt;mã CLB&gt;-&lt;6 chữ số theo CLB&gt;. Các cột *Snapshot chụp lúc sinh; in lại ghi "bản sao".
 */
@Entity
@Table(name = "receipts")
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class Receipt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false)
    private Long tenantId;

    @Column(name = "branch_id", nullable = false)
    private Long branchId;

    @Column(name = "payment_id", nullable = false)
    private Long paymentId;

    @Column(name = "order_id", nullable = false)
    private Long orderId;

    @Column(name = "receipt_no", nullable = false, length = 40)
    private String receiptNo;

    @Column(name = "seq_no", nullable = false)
    private Long seqNo;

    @Column(name = "issued_at", nullable = false)
    private OffsetDateTime issuedAt;

    /** Null khi hệ thống sinh (job / lượt không người đăng nhập). */
    @Column(name = "issued_by")
    private Long issuedBy;

    @Column(name = "payer_customer_id")
    private Long payerCustomerId;

    @Column(name = "payer_name_snapshot", length = 200)
    private String payerNameSnapshot;

    @Column(name = "method_snapshot", nullable = false, length = 30)
    private String methodSnapshot;

    @Column(name = "amount_snapshot", nullable = false, precision = 18, scale = 2)
    private BigDecimal amountSnapshot;

    @Column(name = "net_amount_snapshot", nullable = false, precision = 18, scale = 2)
    private BigDecimal netAmountSnapshot;

    @Column(name = "tax_amount_snapshot", nullable = false, precision = 18, scale = 2)
    private BigDecimal taxAmountSnapshot;

    @Column(name = "collected_by", nullable = false)
    private Long collectedBy;

    @Column(name = "print_count", nullable = false)
    private Integer printCount;

    @Column(name = "last_printed_at")
    private OffsetDateTime lastPrintedAt;

    @Column(name = "last_printed_by")
    private Long lastPrintedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = createdAt;
        if (issuedAt == null) issuedAt = createdAt;
        if (printCount == null) printCount = 0;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
