package vn.vfl.crm.entity.customer;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.Generated;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.hibernate.generator.EventType;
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

    /** Sinh bởi DB: 'CUS-' + nextval('customer_code_seq'), tối thiểu 4 chữ số (V27). */
    @Generated(event = EventType.INSERT)
    @Column(name = "customer_code", nullable = false, length = 30, insertable = false, updatable = false)
    private String customerCode;

    @Column(name = "full_name", nullable = false, length = 150)
    private String fullName;

    @Column(name = "phone", length = 30)
    private String phone;

    /** Cột generated: phone IS NOT NULL AND btrim(phone) <> ''. Chỉ đọc. */
    @Generated(event = {EventType.INSERT, EventType.UPDATE})
    @Column(name = "has_phone", insertable = false, updatable = false)
    private Boolean hasPhone;

    /** Link Facebook cá nhân. */
    @Column(name = "facebook_url", length = 500)
    private String facebookUrl;

    /** Page-scoped ID trên Facebook Page. */
    @Column(name = "facebook_psid", length = 100)
    private String facebookPsid;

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

    /** Hồ sơ mở rộng theo bước (Progressive Profile): khoá → giá trị, "_na" = ô Không áp dụng. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "profile_data", nullable = false, columnDefinition = "jsonb")
    private String profileData;

    @Column(name = "archived_at")
    private OffsetDateTime archivedAt;

    /** SYS-11: lý do ngừng dùng hồ sơ (archived_at là mốc ngừng dùng). */
    @Column(name = "archived_reason", columnDefinition = "text")
    private String archivedReason;

    @Column(name = "archived_by")
    private Long archivedBy;

    /** SYS-11: hồ sơ được giữ lại khi ngừng dùng hồ sơ trùng. */
    @Column(name = "kept_customer_id")
    private Long keptCustomerId;

    /** SYS-08: hồ sơ người giám hộ của khách dưới 18 tuổi. */
    @Column(name = "guardian_customer_id")
    private Long guardianCustomerId;

    @Column(name = "guardian_relation", length = 30)
    private String guardianRelation;

    /** V93: guardian typed on the child's profile (name, phone, ID / passport number encrypted). */
    @Column(name = "guardian_name", length = 150)
    private String guardianName;

    @Column(name = "guardian_phone", length = 30)
    private String guardianPhone;

    @Column(name = "guardian_id_number_encrypted", columnDefinition = "text")
    private String guardianIdNumberEncrypted;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = OffsetDateTime.now();
        if (profileData == null) profileData = "{}";
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
