package vn.vfl.crm.entity.sales;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.tenant.Tenant;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(name = "sales_credit_events",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "payment_allocation_id", "attribution_id"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class SalesCreditEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payment_allocation_id", nullable = false)
    private PaymentAllocation paymentAllocation;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "attribution_id", nullable = false)
    private SalesAttribution attribution;

    @Column(name = "recognized_at", nullable = false)
    private OffsetDateTime recognizedAt;

    @Column(name = "basis", nullable = false, length = 30)
    private String basis;

    @Column(name = "share_ratio_snapshot", nullable = false, precision = 7, scale = 6)
    private BigDecimal shareRatioSnapshot;

    @Column(name = "credited_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal creditedAmount;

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
