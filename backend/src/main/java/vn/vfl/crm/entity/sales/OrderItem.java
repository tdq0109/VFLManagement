package vn.vfl.crm.entity.sales;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.tenant.Tenant;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(name = "order_items",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "order_id", "line_no"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class OrderItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;

    @Column(name = "line_no", nullable = false)
    private Integer lineNo;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_version_id", nullable = false)
    private ProductVersion productVersion;

    /** new | renew | upgrade | extend | transfer (CHECK constraint, DB default 'new'). */
    @Column(name = "sale_type", nullable = false, length = 20)
    private String saleType;

    @Column(name = "description_snapshot", nullable = false, length = 255)
    private String descriptionSnapshot;

    @Column(name = "quantity", nullable = false)
    private Integer quantity;

    @Column(name = "unit_price_gross", nullable = false, precision = 18, scale = 2)
    private BigDecimal unitPriceGross;

    @Column(name = "discount_rate", nullable = false, precision = 7, scale = 6)
    private BigDecimal discountRate;

    @Column(name = "discount_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal discountAmount;

    @Column(name = "discount_reason", columnDefinition = "text")
    private String discountReason;

    @Column(name = "tax_rate", nullable = false, precision = 7, scale = 6)
    private BigDecimal taxRate;

    @Column(name = "gross_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal grossAmount;

    @Column(name = "tax_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal taxAmount;

    @Column(name = "net_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal netAmount;

    /**
     * QĐ1 (V39): {@code false} = {@code unit_price_gross} / {@code discount_amount} là tiền CHƯA VAT
     * và thuế được cộng thêm ({@code net = qty × đơn giá − giảm}); {@code true} = dòng lập trước V39,
     * đơn giá đã gồm thuế ({@code gross = qty × đơn giá − giảm}). {@code ck_order_items_7} kiểm theo cờ.
     * Dòng mới luôn {@code false} — xem {@link vn.vfl.crm.service.sales.pricing.ThueVat}.
     */
    @Column(name = "price_includes_tax", nullable = false)
    private Boolean priceIncludesTax;

    @Column(name = "is_gift", nullable = false)
    private Boolean isGift;

    @Column(name = "gift_description", columnDefinition = "text")
    private String giftDescription;

    @Column(name = "bonus_sessions", nullable = false)
    private Integer bonusSessions;

    @Column(name = "bonus_days", nullable = false)
    private Integer bonusDays;

    @Column(name = "bonus_months", nullable = false)
    private Integer bonusMonths;

    /** V80: hand-typed part of the gifts above (programme gifts are the rest). */
    @Column(name = "manual_bonus_months", nullable = false)
    private Integer manualBonusMonths;

    @Column(name = "manual_bonus_days", nullable = false)
    private Integer manualBonusDays;

    @Column(name = "manual_bonus_sessions", nullable = false)
    private Integer manualBonusSessions;

    /**
     * Ngày bắt đầu hiệu lực người bán hẹn với khách; {@code null} = từ thời điểm kích hoạt.
     *
     * <p>Đọc lúc kích hoạt để quyết định gói sống ngay ({@code active}) hay hẹn trước
     * ({@code scheduled}). Trước V16 ô "Ngày bắt đầu hiệu lực" trên form nhận giá trị rồi bỏ
     * đi — không cột nào lưu, nên trạng thái {@code scheduled} không thể đạt tới từ giao diện.
     */
    @Column(name = "requested_start_at")
    private OffsetDateTime requestedStartAt;

    /**
     * Director approval of a start date beyond {@code membership.activation.autoStartDays}
     * after signing (V88): {@code null} = not needed, {@code pending}, {@code approved},
     * {@code rejected}.
     */
    @Column(name = "start_approval_status")
    private String startApprovalStatus;

    @Column(name = "start_approval_by")
    private Long startApprovalBy;

    @Column(name = "start_approval_at")
    private OffsetDateTime startApprovalAt;

    @Column(name = "start_approval_note")
    private String startApprovalNote;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = OffsetDateTime.now();
        if (quantity == null) quantity = 1;
        if (saleType == null) saleType = "new";
        if (discountRate == null) discountRate = BigDecimal.ZERO;
        if (discountAmount == null) discountAmount = BigDecimal.ZERO;
        if (isGift == null) isGift = false;
        if (priceIncludesTax == null) priceIncludesTax = false;
        if (bonusSessions == null) bonusSessions = 0;
        if (bonusDays == null) bonusDays = 0;
        if (bonusMonths == null) bonusMonths = 0;
        if (manualBonusMonths == null) manualBonusMonths = 0;
        if (manualBonusDays == null) manualBonusDays = 0;
        if (manualBonusSessions == null) manualBonusSessions = 0;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
