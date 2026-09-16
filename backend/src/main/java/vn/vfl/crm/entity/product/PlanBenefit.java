package vn.vfl.crm.entity.product;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.platform.ServiceType;
import vn.vfl.crm.entity.tenant.Tenant;

import java.time.LocalTime;
import java.time.OffsetDateTime;

@Entity
@Table(name = "plan_benefits",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "product_version_id", "service_type_id", "usage_kind"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class PlanBenefit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_version_id", nullable = false)
    private ProductVersion productVersion;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "service_type_id", nullable = false)
    private ServiceType serviceType;

    @Column(name = "usage_kind", nullable = false, length = 20)
    private String usageKind;

    @Column(name = "allocation_scope", nullable = false, length = 20)
    private String allocationScope;

    @Column(name = "total_units")
    private Integer totalUnits;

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
        if (allocationScope == null) allocationScope = "shared";
        if (unitsPerUse == null) unitsPerUse = 1;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
