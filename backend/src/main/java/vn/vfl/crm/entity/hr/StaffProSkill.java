package vn.vfl.crm.entity.hr;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.tenant.Tenant;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** Hồ sơ chuyên môn HLV (Pro Skill) + đơn giá dạy lớp 60′ / SGT. */
@Entity
@Table(name = "staff_pro_skills")
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class StaffProSkill {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @Column(name = "photo_url", columnDefinition = "text")
    private String photoUrl;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "coach_types", nullable = false, columnDefinition = "jsonb")
    private String coachTypes;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "specialties", nullable = false, columnDefinition = "jsonb")
    private String specialties;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "certs", nullable = false, columnDefinition = "jsonb")
    private String certs;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "bio", nullable = false, columnDefinition = "jsonb")
    private String bio;

    @Column(name = "rank", length = 20)
    private String rank;

    @Column(name = "rate_class", precision = 18, scale = 0)
    private BigDecimal rateClass;

    @Column(name = "rate_sgt", precision = 18, scale = 0)
    private BigDecimal rateSgt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = OffsetDateTime.now();
        if (coachTypes == null) coachTypes = "[]";
        if (specialties == null) specialties = "[]";
        if (certs == null) certs = "[]";
        if (bio == null) bio = "{}";
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
