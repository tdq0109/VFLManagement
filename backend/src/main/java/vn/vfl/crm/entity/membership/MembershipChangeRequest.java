package vn.vfl.crm.entity.membership;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.tenant.Tenant;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(name = "membership_change_requests",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "applied_change_id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "idempotency_key"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class MembershipChangeRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "membership_id", nullable = false)
    private Membership membership;

    @Column(name = "request_type", nullable = false, length = 30)
    private String requestType;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "requested_by", nullable = false)
    private User requestedBy;

    @Column(name = "requested_at", nullable = false)
    private OffsetDateTime requestedAt;

    @Column(name = "effective_at", nullable = false)
    private OffsetDateTime effectiveAt;

    @Column(name = "expected_membership_updated_at", nullable = false)
    private OffsetDateTime expectedMembershipUpdatedAt;

    @Column(name = "reason", nullable = false, columnDefinition = "text")
    private String reason;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "new_customer_id")
    private Customer newCustomer;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "old_participant_id")
    private MembershipParticipant oldParticipant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "replacement_membership_id")
    private Membership replacementMembership;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "related_order_item_id")
    private OrderItem relatedOrderItem;

    /** Bắt buộc với upgrade (ck_v2_membership_change_requests_8). */
    @Column(name = "target_product_version_id")
    private Long targetProductVersionId;

    @Column(name = "proposed_valid_until")
    private OffsetDateTime proposedValidUntil;

    /**
     * Phí chuyển nhượng — số tiền <strong>NHẬP TAY</strong>, không phải công thức.
     *
     * <p>P05 để ngỏ cách tính phí, nên {@code TransferApplyHandler} từng từ chối áp dụng khi
     * tenant có thu phí: bịa một công thức tính tiền tệ hơn là không chạy. Chủ dự án đã chốt
     * phí được nhập vào, nên con số đến từ người yêu cầu và được người duyệt nhìn thấy nguyên
     * vẹn.
     *
     * <p>{@code null} = chưa nhập. {@code 0} = miễn phí. Khác 0 bắt buộc có
     * {@link #transferFeeReason} — {@code ck_mcr_transfer_fee} thi hành ở DB.
     */
    @Column(name = "transfer_fee_amount", precision = 18, scale = 2)
    private BigDecimal transferFeeAmount;

    @Column(name = "transfer_fee_reason", columnDefinition = "text")
    private String transferFeeReason;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "proposal", nullable = false, columnDefinition = "jsonb")
    private String proposal;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "decided_by")
    private User decidedBy;

    @Column(name = "decided_at")
    private OffsetDateTime decidedAt;

    @Column(name = "decision_reason", columnDefinition = "text")
    private String decisionReason;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "applied_change_id")
    private MembershipChange appliedChange;

    @Column(name = "applied_at")
    private OffsetDateTime appliedAt;

    @Column(name = "idempotency_key", nullable = false, length = 150)
    private String idempotencyKey;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    /** V35 (MEM-10): bên khởi xướng huỷ gói — {@code customer} | {@code club}; chỉ cho yêu cầu huỷ. */
    @Column(name = "cancel_initiator", length = 10)
    private String cancelInitiator;

    /** V38 (MEM-09, RV-T39): lý do gia hạn — den_bu | cham_soc | mua_them | khac; chỉ cho gia hạn. */
    @Column(name = "extension_reason", length = 20)
    private String extensionReason;

    @PrePersist
    protected void onCreate() {
        if (requestedAt == null) requestedAt = OffsetDateTime.now();
        updatedAt = OffsetDateTime.now();
        if (status == null) status = "requested";
        if (proposal == null) proposal = "{}";
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
