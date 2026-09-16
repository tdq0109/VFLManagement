package vn.vfl.crm.entity.booking;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.platform.ServiceType;
import vn.vfl.crm.entity.platform.Space;
import vn.vfl.crm.entity.tenant.Tenant;

import java.time.LocalDateTime;
import java.time.LocalDate;
import java.time.OffsetDateTime;

@Entity
@Table(name = "class_series",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class ClassSeries {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "branch_id", nullable = false)
    private Branch branch;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "space_id")
    private Space space;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "service_type_id", nullable = false)
    private ServiceType serviceType;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "default_instructor_id")
    private Employee defaultInstructor;

    @Column(name = "starts_local", nullable = false)
    private LocalDateTime startsLocal;

    @Column(name = "timezone", nullable = false, length = 64)
    private String timezone;

    @Column(name = "duration_minutes", nullable = false)
    private Integer durationMinutes;

    @Column(name = "recurrence_rule", nullable = false, columnDefinition = "text")
    private String recurrenceRule;

    @Column(name = "effective_until")
    private LocalDate effectiveUntil;

    @Column(name = "capacity", nullable = false)
    private Integer capacity;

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
        if (timezone == null) timezone = "Asia/Ho_Chi_Minh";
        if (isActive == null) isActive = true;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
