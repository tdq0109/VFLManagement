package vn.vfl.crm.entity.trial;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * Vé trải nghiệm (CRM-08, mục 6.17, V36).
 *
 * <p>Chụp lại cấu hình của phiên bản sản phẩm lúc cấp (BR-36): đổi cấu hình loại vé sau đó không
 * đổi vé đã cấp. Khoá ngoại để dạng id: vé được đọc theo lô bằng truy vấn, không đi qua quan hệ.
 *
 * <p>Trạng thái: {@code pending_payment} (vé có phí chưa thu đủ — chưa dùng được),
 * {@code active} (Còn hiệu lực), {@code used_up} (Đã dùng hết), {@code expired} (Hết hạn),
 * {@code cancelled} (Đã hủy).
 */
@Entity
@Table(name = "trial_passes")
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class TrialPass {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private Long tenantId;

    @Column(name = "code", nullable = false, length = 20)
    private String code;

    @Column(name = "product_id", nullable = false)
    private Long productId;

    @Column(name = "product_version_id", nullable = false)
    private Long productVersionId;

    @Column(name = "customer_id", nullable = false)
    private Long customerId;

    @Column(name = "lead_id")
    private Long leadId;

    @Column(name = "branch_id", nullable = false)
    private Long branchId;

    /** mbs | pt | class */
    @Column(name = "service", nullable = false, length = 10)
    private String service;

    /** sessions | days */
    @Column(name = "mode", nullable = false, length = 10)
    private String mode;

    @Column(name = "units_total")
    private Integer unitsTotal;

    @Column(name = "units_used", nullable = false)
    private Integer unitsUsed;

    @Column(name = "days_total")
    private Integer daysTotal;

    /** issue | first_use */
    @Column(name = "day_basis", length = 10)
    private String dayBasis;

    @Column(name = "price_gross", nullable = false, precision = 18, scale = 2)
    private BigDecimal priceGross;

    @Column(name = "order_id")
    private Long orderId;

    @Column(name = "order_item_id")
    private Long orderItemId;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "issued_at", nullable = false)
    private OffsetDateTime issuedAt;

    @Column(name = "issued_by", nullable = false)
    private Long issuedBy;

    @Column(name = "first_used_at")
    private OffsetDateTime firstUsedAt;

    /** Mốc LOẠI TRỪ: dùng được khi {@code now < valid_to}. */
    @Column(name = "valid_to")
    private OffsetDateTime validTo;

    @Column(name = "used_up_at")
    private OffsetDateTime usedUpAt;

    @Column(name = "expired_at")
    private OffsetDateTime expiredAt;

    @Column(name = "cancelled_at")
    private OffsetDateTime cancelledAt;

    @Column(name = "cancelled_by")
    private Long cancelledBy;

    @Column(name = "cancel_reason", columnDefinition = "text")
    private String cancelReason;

    /** JOB-14 đã tạo việc nhắc sale cho vé này chưa — mỗi vé nhắc một lần. */
    @Column(name = "reminder_sent_at")
    private OffsetDateTime reminderSentAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        OffsetDateTime now = OffsetDateTime.now();
        createdAt = now;
        updatedAt = now;
        if (issuedAt == null) issuedAt = now;
        if (unitsUsed == null) unitsUsed = 0;
        if (priceGross == null) priceGross = BigDecimal.ZERO;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
