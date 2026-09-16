package vn.vfl.crm.entity.customer;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.tenant.Tenant;

import java.time.LocalDate;
import java.time.OffsetDateTime;

@Entity
@Table(name = "customers",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "customer_code"}),
        @UniqueConstraint(columnNames = {"tenant_id", "identity_lookup_hash"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class Customer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @Column(name = "customer_code", nullable = false, length = 30)
    private String customerCode;

    @Column(name = "full_name", nullable = false, length = 150)
    private String fullName;

    @Column(name = "phone", length = 30)
    private String phone;

    @Column(name = "email", length = 254)
    private String email;

    @Column(name = "date_of_birth")
    private LocalDate dateOfBirth;

    @Column(name = "gender", length = 30)
    private String gender;

    @Column(name = "identity_number_encrypted", columnDefinition = "text")
    private String identityNumberEncrypted;

    @Column(name = "identity_lookup_hash", length = 128)
    private String identityLookupHash;

    @Column(name = "address", columnDefinition = "text")
    private String address;

    @Column(name = "avatar_url", columnDefinition = "text")
    private String avatarUrl;

    @Column(name = "emergency_contact_name", length = 150)
    private String emergencyContactName;

    @Column(name = "emergency_contact_phone", length = 30)
    private String emergencyContactPhone;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_id")
    private LeadSource source;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_detail_id")
    private SourceDetail sourceDetail;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "referred_by_customer_id")
    private Customer referredByCustomer;

    @Column(name = "marketing_consent_at")
    private OffsetDateTime marketingConsentAt;

    @Column(name = "notes", columnDefinition = "text")
    private String notes;

    @Column(name = "archived_at")
    private OffsetDateTime archivedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = OffsetDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
