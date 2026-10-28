package vn.vfl.crm.entity.customer;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.platform.ServiceType;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.Payment;
import vn.vfl.crm.entity.tenant.Tenant;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(name = "leads",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class Lead {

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
    /** NULL = lead chưa gắn CLB (pool chung); gắn khi chốt hợp đồng. */
    @JoinColumn(name = "branch_id")
    private Branch branch;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_id")
    private LeadSource source;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_detail_id")
    private SourceDetail sourceDetail;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assigned_sale_id")
    private Employee assignedSale;

    @Column(name = "stage", nullable = false, length = 30)
    private String stage;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "interested_service_id")
    private ServiceType interestedService;

    /** Nhu cầu của khách. */
    @Column(name = "need_note", columnDefinition = "text")
    private String needNote;

    @Column(name = "next_follow_up_at")
    private OffsetDateTime nextFollowUpAt;

    @Column(name = "closed_at")
    private OffsetDateTime closedAt;

    @Column(name = "lost_reason", columnDefinition = "text")
    private String lostReason;

    @Column(name = "opportunity_type", nullable = false, length = 20)
    private String opportunityType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_membership_id")
    private Membership sourceMembership;

    @Column(name = "won_at")
    private OffsetDateTime wonAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "won_payment_id")
    private Payment wonPayment;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "won_order_id")
    private Order wonOrder;

    /** Mã Quan tâm của cơ hội này — mảng JSON, vd ["pt","pilates"]. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "interests", nullable = false, columnDefinition = "jsonb")
    private String interests;

    /** Mã Mục tiêu tập luyện — mảng JSON. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "goals", nullable = false, columnDefinition = "jsonb")
    private String goals;

    /** Ngân sách khách sẵn sàng chi mỗi tháng, VND chưa VAT. */
    @Column(name = "monthly_budget", precision = 18, scale = 0)
    private BigDecimal monthlyBudget;

    /** CRM-10: giá trị dự kiến (VND). */
    @Column(name = "expected_value", precision = 18, scale = 0)
    private BigDecimal expectedValue;

    /** CRM-10: ngày dự kiến chốt. */
    @Column(name = "expected_close_date")
    private java.time.LocalDate expectedCloseDate;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = OffsetDateTime.now();
        if (stage == null) stage = "new";
        if (opportunityType == null) opportunityType = "new_sale";
        if (interests == null) interests = "[]";
        if (goals == null) goals = "[]";
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
