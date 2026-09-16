package vn.vfl.crm.entity.tenant;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.platform.AppRole;
import vn.vfl.crm.entity.platform.User;

import java.time.OffsetDateTime;

@Entity
@Table(name = "tenant_user_roles",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "user_id", "role_id"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class TenantUserRole {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "role_id", nullable = false)
    private AppRole role;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
    }
}
