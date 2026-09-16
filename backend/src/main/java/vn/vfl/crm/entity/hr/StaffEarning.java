package vn.vfl.crm.entity.hr;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.sales.SalesCreditEvent;
import vn.vfl.crm.entity.booking.SessionStaff;
import vn.vfl.crm.entity.tenant.Tenant;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(name = "staff_earnings",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "sales_credit_event_id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "session_staff_id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "reverses_earning_id"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class StaffEarning {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "branch_id", nullable = false)
    private Branch branch;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "compensation_term_id")
    private CompensationTerm compensationTerm;

    @Column(name = "earning_type", nullable = false, length = 20)
    private String earningType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "sales_credit_event_id")
    private SalesCreditEvent salesCreditEvent;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "session_staff_id")
    private SessionStaff sessionStaff;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reverses_earning_id")
    private StaffEarning reversesEarning;

    @Column(name = "earned_at", nullable = false)
    private OffsetDateTime earnedAt;

    @Column(name = "basis_amount", precision = 18, scale = 2)
    private BigDecimal basisAmount;

    @Column(name = "rate_snapshot", precision = 12, scale = 6)
    private BigDecimal rateSnapshot;

    @Column(name = "amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal amount;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "approved_by")
    private User approvedBy;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "calculation_snapshot", columnDefinition = "jsonb")
    private String calculationSnapshot;

    @Column(name = "notes", columnDefinition = "text")
    private String notes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = OffsetDateTime.now();
        if (status == null) status = "pending";
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
