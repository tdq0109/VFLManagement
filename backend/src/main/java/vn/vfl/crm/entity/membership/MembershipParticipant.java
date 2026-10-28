package vn.vfl.crm.entity.membership;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.tenant.Tenant;

import java.time.OffsetDateTime;

@Entity
@Table(name = "membership_participants",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "membership_id", "customer_id", "valid_from"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class MembershipParticipant {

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
    @JoinColumn(name = "customer_id")
    private Customer customer;

    @Column(name = "is_bearer", nullable = false)
    private Boolean isBearer;

    @Column(name = "valid_from", nullable = false)
    private OffsetDateTime validFrom;

    @Column(name = "valid_until")
    private OffsetDateTime validUntil;

    @Column(name = "relationship_label", length = 50)
    private String relationshipLabel;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = OffsetDateTime.now();
        if (isBearer == null) isBearer = false;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
