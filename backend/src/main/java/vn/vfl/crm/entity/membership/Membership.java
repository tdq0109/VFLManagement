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

    /** S-15: the product's minimum activation amount as sold; when set it replaces the ratio snapshot. */
    @Column(name = "activation_min_amount_snapshot", precision = 18, scale = 2)
    private BigDecimal activationMinAmountSnapshot;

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

    /**
     * Vì sao lần thử kích hoạt GẦN NHẤT không thành — mã {@code ConditionCode} ổn định.
     *
     * <p>{@code null} = không vướng gì, hoặc chưa ai thử. Phân biệt hai trường hợp đó bằng
     * {@link #lastActivationAttemptAt}: cả hai đều để gói ở {@code pending}, nhưng "chưa thử"
     * và "đã thử và hỏng" cần hai câu trả lời khác nhau ở màn Hội viên.
     *
     * <p>Đây là TRẠNG THÁI HIỆN TẠI, không phải lịch sử — mỗi lần thử ghi đè lần trước. Lịch sử
     * nằm ở {@code audit_logs}.
     *
     * <p>{@code ck_memberships_activation_block} buộc trường này và {@link #activationBlockDetail}
     * cùng có hoặc cùng không: một mã trần không giúp được người vận hành, còn một câu mô tả
     * không có mã thì FE không rẽ nhánh được.
     */
    @Column(name = "activation_block_code", length = 40)
    private String activationBlockCode;

    /** Lý do đọc được của {@link #activationBlockCode}. */
    @Column(name = "activation_block_detail", columnDefinition = "text")
    private String activationBlockDetail;

    /** Lần thử kích hoạt gần nhất; {@code null} = chưa ai thử. */
    @Column(name = "last_activation_attempt_at")
    private OffsetDateTime lastActivationAttemptAt;

    /**
     * Thời điểm gói hẹn bắt đầu có hiệu lực — chỉ có giá trị khi {@code status = "scheduled"}.
     *
     * <p>Hiện luôn bằng {@link #validFrom}, nhưng là hai khái niệm khác nhau và sẽ tách khi có
     * nghiệp vụ dời ngày bắt đầu: {@code validFrom} là thứ tính hạn dùng, còn cột này là thứ
     * {@code MembershipScheduleService} quét. Tách sẵn để job khỏi phải đoán ý của
     * {@code validFrom}.
     *
     * <p>{@code ck_memberships_scheduled_at} buộc nó có mặt đúng khi trạng thái là
     * {@code scheduled}: một gói đã {@code active} còn mang mốc hẹn cũ sẽ bị job quét lại và
     * kích hoạt lần hai.
     */
    @Column(name = "scheduled_activation_at")
    private OffsetDateTime scheduledActivationAt;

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
