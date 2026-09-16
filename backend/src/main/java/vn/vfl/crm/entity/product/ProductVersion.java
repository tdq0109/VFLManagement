package vn.vfl.crm.entity.product;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.tenant.Tenant;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(name = "product_versions",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "product_id", "version_no"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class ProductVersion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @Column(name = "version_no", nullable = false)
    private Integer versionNo;

    @Column(name = "valid_from", nullable = false)
    private OffsetDateTime validFrom;

    @Column(name = "valid_to")
    private OffsetDateTime validTo;

    @Column(name = "list_price_gross", nullable = false, precision = 18, scale = 2)
    private BigDecimal listPriceGross;

    @Column(name = "tax_rate", nullable = false, precision = 7, scale = 6)
    private BigDecimal taxRate;

    @Column(name = "duration_months", nullable = false)
    private Integer durationMonths;

    @Column(name = "duration_days", nullable = false)
    private Integer durationDays;

    @Column(name = "max_participants", nullable = false)
    private Integer maxParticipants;

    @Column(name = "activation_payment_ratio", nullable = false, precision = 7, scale = 6)
    private BigDecimal activationPaymentRatio;

    @Column(name = "max_freeze_count")
    private Integer maxFreezeCount;

    @Column(name = "max_freeze_days")
    private Integer maxFreezeDays;

    @Column(name = "cancel_cutoff_minutes", nullable = false)
    private Integer cancelCutoffMinutes;

    @Column(name = "deduct_late_cancel", nullable = false)
    private Boolean deductLateCancel;

    @Column(name = "deduct_no_show", nullable = false)
    private Boolean deductNoShow;

    @Column(name = "terms", columnDefinition = "text")
    private String terms;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = OffsetDateTime.now();
        if (durationMonths == null) durationMonths = 0;
        if (durationDays == null) durationDays = 0;
        if (maxParticipants == null) maxParticipants = 1;
        if (activationPaymentRatio == null) activationPaymentRatio = BigDecimal.ONE;
        if (cancelCutoffMinutes == null) cancelCutoffMinutes = 0;
        if (deductLateCancel == null) deductLateCancel = false;
        if (deductNoShow == null) deductNoShow = false;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
