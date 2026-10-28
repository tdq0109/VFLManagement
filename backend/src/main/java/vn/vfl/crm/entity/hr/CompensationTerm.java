package vn.vfl.crm.entity.hr;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.tenant.Tenant;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * Điều khoản lương theo thời gian. Màn Nhân sự dùng base_amount = LƯƠNG TỔNG P1+P2 / tháng
 * (cơ chế 3P, calculation_policy = 'vfl_3p'); dòng đang hiệu lực có valid_until = null.
 */
@Entity
@Table(name = "compensation_terms",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "employee_id", "valid_from"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class CompensationTerm {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @Column(name = "valid_from", nullable = false)
    private LocalDate validFrom;

    @Column(name = "valid_until")
    private LocalDate validUntil;

    @Column(name = "pay_basis", nullable = false, length = 20)
    private String payBasis;

    @Column(name = "base_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal baseAmount;

    @Column(name = "standard_hours_per_month", precision = 8, scale = 2)
    private BigDecimal standardHoursPerMonth;

    @Column(name = "overtime_multiplier", nullable = false, precision = 6, scale = 3)
    private BigDecimal overtimeMultiplier;

    @Column(name = "default_session_fee", nullable = false, precision = 18, scale = 2)
    private BigDecimal defaultSessionFee;

    @Column(name = "commission_rate", nullable = false, precision = 7, scale = 6)
    private BigDecimal commissionRate;

    // varchar(3), NOT char(3), even though CRM_Phase_1_v2.dbml declares char(3).
    //
    // The running database stores this as varchar. Mapping it to CHAR makes Hibernate's
    // ddl-auto=validate reject the real schema at startup, which is how BE-13 broke the
    // application: it matched the entity to the generated test schema instead of to the
    // database the application actually connects to. Changing the column type is a migration
    // on live data and a decision for the schema owner, not a side effect of a test fix.
    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "calculation_policy", nullable = false, columnDefinition = "text")
    private String calculationPolicy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = OffsetDateTime.now();
        if (overtimeMultiplier == null) overtimeMultiplier = BigDecimal.ONE;
        if (defaultSessionFee == null) defaultSessionFee = BigDecimal.ZERO;
        if (commissionRate == null) commissionRate = BigDecimal.ZERO;
        if (currency == null) currency = "VND";
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
