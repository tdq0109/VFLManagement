package vn.vfl.crm.entity.sales;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.product.Promotion;
import vn.vfl.crm.entity.tenant.Tenant;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * Nguồn giảm giá của MỘT hợp đồng (bảng {@code contract_discounts}).
 *
 * <h2>Một nguồn, không cộng dồn</h2>
 *
 * D09: Phase 1 chọn chương trình <em>hoặc</em> nhập tay số tiền, không cả hai. Luật đó được
 * thi hành bằng unique index {@code ux_contract_discounts_order} trên
 * {@code (tenant_id, order_id)} — không thể có hai dòng giảm cho cùng một đơn, kể cả khi hai
 * request chạy song song.
 *
 * <h2>Snapshot, không phải tham chiếu</h2>
 *
 * {@link #promotion} giữ liên kết để truy vết, nhưng mã, tên, kiểu và giá trị chương trình
 * được <strong>chụp lại</strong> vào các cột {@code *Snapshot}. Sửa chương trình gốc sau đó
 * không được đổi tiền của một hợp đồng đã ký (§4.1 quy tắc 8) — và nếu chỉ giữ khoá ngoại thì
 * mọi lần in lại hợp đồng cũ sẽ ra một con số khác.
 *
 * <h2>Trần 30% nằm ở DB</h2>
 *
 * {@code ck_contract_discounts_cap} bắt {@code cap_amount = round(base_amount × 0.30)} và
 * {@code discount_amount ≤ cap_amount}. Service đã kiểm, nhưng một luật về tiền chỉ sống trong
 * code là một luật mà lần sửa tới có thể bỏ qua.
 */
@Entity
@Table(name = "contract_discounts",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "order_id", "source"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class ContractDiscount {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;

    /** {@code program} | {@code manual}. */
    @Column(name = "source", nullable = false, length = 20)
    private String source;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "promotion_id")
    private Promotion promotion;

    @Column(name = "promotion_code_snapshot", length = 40)
    private String promotionCodeSnapshot;

    @Column(name = "promotion_name_snapshot", length = 150)
    private String promotionNameSnapshot;

    /** {@code percent} | {@code amount} — xem D-SPEC-03. */
    @Column(name = "promotion_kind_snapshot", length = 20)
    private String promotionKindSnapshot;

    @Column(name = "promotion_value_snapshot", precision = 18, scale = 4)
    private BigDecimal promotionValueSnapshot;

    /** Bắt buộc khi {@code source = manual}: tiền giảm không lý do là tiền không ai chịu. */
    @Column(name = "manual_reason", columnDefinition = "text")
    private String manualReason;

    /** Tổng giá niêm yết × số lượng, TRƯỚC mọi khoản giảm. Căn cứ tính trần. */
    @Column(name = "base_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal baseAmount;

    /** Phần giảm do hạ đơn giá từng dòng. */
    @Column(name = "line_discount", nullable = false, precision = 18, scale = 2)
    private BigDecimal lineDiscount;

    /** Phần giảm do chương trình hoặc nhập tay. */
    @Column(name = "source_discount", nullable = false, precision = 18, scale = 2)
    private BigDecimal sourceDiscount;

    /** {@code lineDiscount + sourceDiscount} — con số chịu trần. */
    @Column(name = "discount_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal discountAmount;

    /** {@code round(baseAmount × 0.30)}. Lưu lại để chứng từ mang đúng con số đã quyết định. */
    @Column(name = "cap_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal capAmount;

    @Column(name = "effective_rate", nullable = false, precision = 7, scale = 6)
    private BigDecimal effectiveRate;

    /**
     * Dấu vân tay của bộ input đã sinh ra các con số này.
     *
     * <p>Lệnh xác nhận gửi lại giá trị nhận từ preview; khác nghĩa là preview đã cũ →
     * {@code QUOTE_CHANGED}, tính lại, không dùng số cũ.
     */
    @Column(name = "pricing_fingerprint", nullable = false, length = 64)
    private String pricingFingerprint;

    @Column(name = "created_by")
    private Long createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = OffsetDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
