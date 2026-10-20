package vn.vfl.crm.entity.voucher;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.tenant.Tenant;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * Một lượt tiêu voucher (bảng {@code voucher_redemptions}) — sổ cái của tính
 * năng này.
 *
 * Mọi giới hạn đều đếm trên bảng này chứ không trên cờ ở nơi khác: tổng lượt
 * của đợt, số lượt mỗi khách, và "mã lẻ chỉ tiêu một lần" (chỉ mục
 * {@code ux_vr_mot_ma_mot_lan}). {@code voucher} để trống nghĩa là lượt tiêu của
 * mã dùng chung.
 *
 * {@code belowFloor} = lượt này kéo giá xuống dưới giá sàn; DB bắt buộc phải có
 * {@code approvedBy} kèm theo, nên không ai phá sàn mà không để lại tên.
 */
@Entity
@Table(name = "voucher_redemptions",
    uniqueConstraints = @UniqueConstraint(columnNames = {"tenant_id", "id"}))
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class VoucherRedemption {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "campaign_id", nullable = false)
    private VoucherCampaign campaign;

    /** Null = lượt tiêu của mã dùng chung. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "voucher_id")
    private Voucher voucher;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id")
    private Customer customer;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id")
    private Order order;

    @Column(name = "discount_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal discountAmount;

    @Column(name = "bonus_sessions")
    private Integer bonusSessions;

    @Column(name = "bonus_months")
    private Integer bonusMonths;

    @Column(name = "bonus_days")
    private Integer bonusDays;

    @Column(name = "below_floor", nullable = false)
    private Boolean belowFloor;

    /** Giám đốc duyệt lượt phá sàn. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "approved_by")
    private User approvedBy;

    @Column(name = "redeemed_at", nullable = false)
    private OffsetDateTime redeemedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "redeemed_by")
    private User redeemedBy;

    /* V35 (đợt C, PAY-10/ORD-03): lượt bị ĐẢO khi đơn huỷ lúc chưa có khoản thu xác nhận.
       Không xoá dòng tiêu; lượt đã đảo không tính vào giới hạn dùng. */
    @Column(name = "reversed_at")
    private OffsetDateTime reversedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reversed_by")
    private User reversedBy;

    @Column(name = "reverse_reason", columnDefinition = "text")
    private String reverseReason;

    @PrePersist
    protected void onCreate() {
        if (redeemedAt == null) redeemedAt = OffsetDateTime.now();
        if (belowFloor == null) belowFloor = false;
        if (discountAmount == null) discountAmount = BigDecimal.ZERO;
    }
}
