package vn.vfl.crm.entity.platform;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.hr.Department;
import vn.vfl.crm.entity.tenant.Tenant;

import java.time.LocalDate;
import java.time.OffsetDateTime;

@Entity
@Table(name = "employees",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "employee_code"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class Employee {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @Column(name = "employee_code", nullable = false, length = 30)
    private String employeeCode;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "home_branch_id", nullable = false)
    private Branch homeBranch;

    @Column(name = "full_name", nullable = false, length = 150)
    private String fullName;

    @Column(name = "display_name", length = 100)
    private String displayName;

    @Column(name = "date_of_birth")
    private LocalDate dateOfBirth;

    @Column(name = "gender", length = 30)
    private String gender;

    @Column(name = "phone", length = 30)
    private String phone;

    @Column(name = "email", length = 254)
    private String email;

    @Column(name = "identity_number_encrypted", columnDefinition = "text")
    private String identityNumberEncrypted;

    @Column(name = "address", columnDefinition = "text")
    private String address;

    @Column(name = "emergency_contact_name", length = 150)
    private String emergencyContactName;

    @Column(name = "emergency_contact_phone", length = 30)
    private String emergencyContactPhone;

    @Column(name = "hire_date", nullable = false)
    private LocalDate hireDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @Column(name = "bank_name", length = 150)
    private String bankName;

    @Column(name = "bank_account_encrypted", columnDefinition = "text")
    private String bankAccountEncrypted;

    @Column(name = "employment_status", nullable = false, length = 20)
    private String employmentStatus;

    @Column(name = "notes", columnDefinition = "text")
    private String notes;

    /** Bộ phận (departments) — null = chưa gán. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "department_id")
    private Department department;

    /** Ngày OFF mặc định trong tuần: 0 = Chủ nhật, 1..6 = Thứ 2..Thứ 7. */
    @Column(name = "default_off_dow")
    private Short defaultOffDow;

    /**
     * V53 — ngoại lệ "Làm việc ở mọi CLB" của riêng người này: true = mọi CLB, false = chỉ CLB đã gán,
     * null = theo cờ của vai trò (app_roles.all_branches). Áp lúc đăng nhập (AuthService).
     */
    @Column(name = "all_branches_override")
    private Boolean allBranchesOverride;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = OffsetDateTime.now();
        if (employmentStatus == null) employmentStatus = "active";
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
