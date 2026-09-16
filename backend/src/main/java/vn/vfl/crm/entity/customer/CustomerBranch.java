package vn.vfl.crm.entity.customer;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.tenant.Tenant;

import java.time.OffsetDateTime;

@Entity
@Table(name = "customer_branches",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "customer_id", "branch_id"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class CustomerBranch {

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

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "archived_at")
    private OffsetDateTime archivedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        if (status == null) status = "active";
    }
}
