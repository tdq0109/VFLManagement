package vn.vfl.crm.entity.customer;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.tenant.Tenant;

import java.time.OffsetDateTime;

@Entity
@Table(name = "club_visits",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class ClubVisit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "branch_id", nullable = false)
    private Branch branch;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "lead_id")
    private Lead lead;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_id")
    private LeadSource source;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_detail_id")
    private SourceDetail sourceDetail;

    @Column(name = "arrived_at", nullable = false)
    private OffsetDateTime arrivedAt;

    @Column(name = "departed_at")
    private OffsetDateTime departedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reception_employee_id")
    private Employee receptionEmployee;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "sale_employee_id")
    private Employee saleEmployee;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pt_employee_id")
    private Employee ptEmployee;

    @Column(name = "outcome", nullable = false, length = 30)
    private String outcome;

    @Column(name = "notes", columnDefinition = "text")
    private String notes;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by")
    private User createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = OffsetDateTime.now();
        if (outcome == null) outcome = "club_tour";
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
