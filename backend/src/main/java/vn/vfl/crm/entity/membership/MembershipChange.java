package vn.vfl.crm.entity.membership;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.tenant.Tenant;

import java.time.OffsetDateTime;

@Entity
@Table(name = "membership_changes",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "freeze_id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "idempotency_key"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class MembershipChange {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "membership_id", nullable = false)
    private Membership membership;

    @Column(name = "change_type", nullable = false, length = 30)
    private String changeType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "freeze_id")
    private MembershipFreeze freeze;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "related_order_item_id")
    private OrderItem relatedOrderItem;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "old_participant_id")
    private MembershipParticipant oldParticipant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "new_participant_id")
    private MembershipParticipant newParticipant;

    @Column(name = "old_valid_until")
    private OffsetDateTime oldValidUntil;

    @Column(name = "new_valid_until")
    private OffsetDateTime newValidUntil;

    @Column(name = "bonus_days", nullable = false)
    private Integer bonusDays;

    @Column(name = "bonus_months", nullable = false)
    private Integer bonusMonths;

    @Column(name = "reason", nullable = false, columnDefinition = "text")
    private String reason;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "approved_by", nullable = false)
    private User approvedBy;

    @Column(name = "applied_at", nullable = false)
    private OffsetDateTime appliedAt;

    @Column(name = "idempotency_key", nullable = false, length = 150)
    private String idempotencyKey;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = OffsetDateTime.now();
        if (bonusDays == null) bonusDays = 0;
        if (bonusMonths == null) bonusMonths = 0;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
