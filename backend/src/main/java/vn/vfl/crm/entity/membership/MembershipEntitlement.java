package vn.vfl.crm.entity.membership;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.platform.ServiceType;
import vn.vfl.crm.entity.tenant.Tenant;

import java.time.LocalTime;
import java.time.OffsetDateTime;

@Entity
@Table(name = "membership_entitlements",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class MembershipEntitlement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "membership_id", nullable = false)
    private Membership membership;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "participant_id")
    private MembershipParticipant participant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "service_type_id", nullable = false)
    private ServiceType serviceType;

    @Column(name = "usage_kind", nullable = false, length = 20)
    private String usageKind;

    @Column(name = "is_unlimited", nullable = false)
    private Boolean isUnlimited;

    @Column(name = "initial_units_snapshot")
    private Integer initialUnitsSnapshot;

    @Column(name = "units_per_use", nullable = false)
    private Integer unitsPerUse;

    @Column(name = "daily_limit")
    private Integer dailyLimit;

    @Column(name = "allowed_weekdays", length = 20)
    private String allowedWeekdays;

    @Column(name = "allowed_start_time")
    private LocalTime allowedStartTime;

    @Column(name = "allowed_end_time")
    private LocalTime allowedEndTime;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = OffsetDateTime.now();
        if (isUnlimited == null) isUnlimited = false;
        if (unitsPerUse == null) unitsPerUse = 1;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
