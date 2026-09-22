package vn.vfl.crm.entity.membership;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.tenant.Tenant;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(name = "memberships",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "membership_no"}),
        @UniqueConstraint(columnNames = {"tenant_id", "order_item_id", "instance_no"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class Membership {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @Column(name = "membership_no", nullable = false, length = 40)
    private String membershipNo;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_item_id", nullable = false)
    private OrderItem orderItem;

    @Column(name = "instance_no", nullable = false)
    private Integer instanceNo;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "previous_membership_id")
    private Membership previousMembership;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "activated_at")
    private OffsetDateTime activatedAt;

    @Column(name = "valid_from")
    private OffsetDateTime validFrom;

    @Column(name = "valid_until")
    private OffsetDateTime validUntil;

    @Column(name = "max_participants_snapshot", nullable = false)
    private Integer maxParticipantsSnapshot;

    /**
     * Chính sách quota đã CHỤP lúc cấp gói: {@code shared} | {@code per_person} | null.
     *
     * <p>Đọc từ bản ghi này, không đọc ngược về {@code ProductVersion}: sửa cấu hình sản phẩm
     * sau khi bán không được đổi quyền lợi của gói đã cấp.
     *
     * <p>{@code ck_memberships_family_needs_policy} bắt buộc khác null khi
     * {@code maxParticipantsSnapshot > 1}.
     */
    @Column(name = "quota_policy_snapshot", length = 20)
    private String quotaPolicySnapshot;

    @Column(name = "activation_payment_ratio_snapshot", nullable = false, precision = 7, scale = 6)
    private BigDecimal activationPaymentRatioSnapshot;

    @Column(name = "cancel_cutoff_minutes_snapshot", nullable = false)
    private Integer cancelCutoffMinutesSnapshot;

    @Column(name = "deduct_late_cancel_snapshot", nullable = false)
    private Boolean deductLateCancelSnapshot;

    @Column(name = "deduct_no_show_snapshot", nullable = false)
    private Boolean deductNoShowSnapshot;

    @Column(name = "max_freeze_count_snapshot")
    private Integer maxFreezeCountSnapshot;

    @Column(name = "max_freeze_days_snapshot")
    private Integer maxFreezeDaysSnapshot;

    @Column(name = "notes", columnDefinition = "text")
    private String notes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = OffsetDateTime.now();
        if (instanceNo == null) instanceNo = 1;
        if (status == null) status = "pending";
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
