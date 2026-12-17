package vn.vfl.crm.entity.platform;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.tenant.Tenant;

import java.time.OffsetDateTime;

@Entity
@Table(name = "users",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "login"}),
        @UniqueConstraint(columnNames = {"tenant_id", "employee_id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "auth_provider", "provider_subject"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "employee_id")
    private Employee employee;

    @Column(name = "login", nullable = false, length = 254)
    private String login;

    @Column(name = "password_hash", columnDefinition = "text")
    private String passwordHash;

    @Column(name = "auth_provider", length = 50)
    private String authProvider;

    @Column(name = "provider_subject", length = 255)
    private String providerSubject;

    @Column(name = "is_active", nullable = false)
    private Boolean isActive;

    /** Quản trị nền tảng: được quản lý mọi doanh nghiệp (khi đăng nhập ở tenant nền tảng). */
    @Column(name = "is_platform_admin", nullable = false)
    private Boolean isPlatformAdmin;

    /** V87: set = shared desk account of this club, never linked to an employee. */
    @Column(name = "desk_branch_id")
    private Long deskBranchId;

    @Column(name = "last_login_at")
    private OffsetDateTime lastLoginAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = OffsetDateTime.now();
        if (isActive == null) isActive = true;
        if (isPlatformAdmin == null) isPlatformAdmin = false;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
