package vn.vfl.crm.entity.membership;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.tenant.Tenant;

import java.time.OffsetDateTime;

@Entity
@Table(name = "usage_ledger",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "reverses_entry_id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "idempotency_key"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class UsageLedger {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "entitlement_id", nullable = false)
    private MembershipEntitlement entitlement;

    @Column(name = "entry_type", nullable = false, length = 20)
    private String entryType;

    @Column(name = "delta_units", nullable = false)
    private Integer deltaUnits;

    @Column(name = "booking_id")
    private Long bookingId;

    @Column(name = "booking_cycle")
    private Integer bookingCycle;

    @Column(name = "access_visit_id")
    private Long accessVisitId;

    @Column(name = "membership_change_id")
    private Long membershipChangeId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reverses_entry_id")
    private UsageLedger reversesEntry;

    @Column(name = "occurred_at", nullable = false)
    private OffsetDateTime occurredAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by", nullable = false)
    private User createdBy;

    @Column(name = "reason", columnDefinition = "text")
    private String reason;

    @Column(name = "idempotency_key", nullable = false, length = 150)
    private String idempotencyKey;

    @PrePersist
    protected void onCreate() {
        if (occurredAt == null) occurredAt = OffsetDateTime.now();
    }
}
