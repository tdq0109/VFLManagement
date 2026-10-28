package vn.vfl.crm.entity.voucher;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.tenant.Tenant;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * Đợt phát hành voucher (bảng {@code voucher_campaigns}).
 *
 * Hai kiểu, khác nhau ở chỗ mã nằm đâu:
 * <ul>
 *   <li>{@code shared} — MỘT mã dùng chung (mã của chính đợt này), ai biết cũng
 *       tiêu được; chặn bằng {@code usageLimitTotal} / {@code usageLimitPerCustomer}.</li>
 *   <li>{@code unique} — sinh N mã lẻ vào bảng {@code vouchers}, mỗi mã tiêu một lần.</li>
 * </ul>
 *
 * Ba kiểu ưu đãi loại trừ nhau, DB chặn bằng {@code ck_voucher_campaigns_benefit}:
 * giảm số tiền, giảm phần trăm (có thể kèm trần tiền), hoặc tặng thêm
 * buổi/tháng/ngày (không giảm tiền).
 */
@Entity
@Table(name = "voucher_campaigns",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "code"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class VoucherCampaign {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @Column(name = "code", nullable = false, length = 40)
    private String code;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    /** shared | unique */
    @Column(name = "kind", nullable = false, length = 20)
    private String kind;

    /** amount | percent | bonus */
    @Column(name = "benefit_kind", nullable = false, length = 20)
    private String benefitKind;

    @Column(name = "discount_amount", precision = 18, scale = 2)
    private BigDecimal discountAmount;

    /** 0–1. */
    @Column(name = "discount_rate", precision = 5, scale = 4)
    private BigDecimal discountRate;

    /** Trần giảm bằng tiền khi giảm theo phần trăm. */
    @Column(name = "max_discount_amount", precision = 18, scale = 2)
    private BigDecimal maxDiscountAmount;

    @Column(name = "bonus_sessions")
    private Integer bonusSessions;

    @Column(name = "bonus_months")
    private Integer bonusMonths;

    @Column(name = "bonus_days")
    private Integer bonusDays;

    @Column(name = "starts_on", nullable = false)
    private LocalDate startsOn;

    @Column(name = "ends_on", nullable = false)
    private LocalDate endsOn;

    @Column(name = "min_order_amount", precision = 18, scale = 2)
    private BigDecimal minOrderAmount;

    @Column(name = "usage_limit_total")
    private Integer usageLimitTotal;

    @Column(name = "usage_limit_per_customer")
    private Integer usageLimitPerCustomer;

    /** Đợt này được phép kéo giá xuống dưới giá sàn — vẫn cần Giám đốc duyệt từng lượt. */
    @Column(name = "allow_below_floor", nullable = false)
    private Boolean allowBelowFloor;

    @Column(name = "is_active", nullable = false)
    private Boolean isActive;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = OffsetDateTime.now();
        if (isActive == null) isActive = true;
        if (allowBelowFloor == null) allowBelowFloor = false;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
