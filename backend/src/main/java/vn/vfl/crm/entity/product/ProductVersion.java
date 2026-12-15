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

    /**
     * KHÔNG CÒN DÙNG — bỏ từ 26/09/2026, hệ thống chỉ bán một mức giá niêm yết.
     * Trước đây là giá sàn (chưa VAT) của version. Giữ ánh xạ cột cho dữ liệu cũ;
     * không code nào đọc/ghi nữa, version mới để null.
     */
    @Column(name = "floor_price_gross", precision = 18, scale = 2)
    private BigDecimal floorPriceGross;

    @Column(name = "tax_rate", nullable = false, precision = 7, scale = 6)
    private BigDecimal taxRate;

    @Column(name = "duration_months", nullable = false)
    private Integer durationMonths;

    @Column(name = "duration_days", nullable = false)
    private Integer durationDays;

    /**
     * Chính sách quota cho gói nhiều người: {@code shared} | {@code per_person} | null.
     *
     * <p>D13: BẮT BUỘC cấu hình cho gói nhiều người, và không được suy từ tên sản phẩm hay từ
     * {@code maxParticipants > 1}. Hai gói cùng 4 người có thể một bên dùng chung quỹ lượt,
     * một bên mỗi người một quỹ — đoán sai là cấp sai quyền lợi.
     *
     * <p>null = chưa cấu hình. Gói một người không cần; gói nhiều người thì KHÔNG BÁN ĐƯỢC.
     */
    @Column(name = "quota_policy", length = 20)
    private String quotaPolicy;

    @Column(name = "max_participants", nullable = false)
    private Integer maxParticipants;

    @Column(name = "activation_payment_ratio", nullable = false, precision = 7, scale = 6)
    private BigDecimal activationPaymentRatio;

    /** S-15: minimum amount (VND) to collect before activation. When set it replaces activationPaymentRatio. */
    @Column(name = "activation_min_amount", precision = 18, scale = 2)
    private BigDecimal activationMinAmount;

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

    /**
     * KHÔNG CÒN DÙNG — bỏ từ 26/09/2026, hệ thống chỉ bán một mức giá niêm yết.
     * Trước đây là chiết khấu tối đa (0..1). Giữ ánh xạ cột cho dữ liệu cũ;
     * không code nào đọc/ghi nữa, version mới để null.
     */
    @Column(name = "max_discount_rate", precision = 5, scale = 4)
    private BigDecimal maxDiscountRate;

    /** Thời lượng một buổi (phút), > 0. */
    @Column(name = "session_minutes")
    private Integer sessionMinutes;

    /** Số lần tối đa một khách được mua, > 0. */
    @Column(name = "purchase_limit_per_customer")
    private Integer purchaseLimitPerCustomer;

    /** Điều kiện được mua (vd: chỉ bán cho cư dân Ecopark). */
    @Column(name = "eligibility_note", columnDefinition = "text")
    private String eligibilityNote;

    /**
     * PRD-02: draft | active | expired (V36). Nhãn đồng bộ từ cửa sổ {@code valid_from/valid_to}
     * — nơi bán vẫn kiểm cửa sổ thời gian, nhãn này để hiển thị và để chặn sửa.
     */
    @Column(name = "status", nullable = false, length = 20)
    private String status;

    /* ── Cấu hình vé trải nghiệm (CRM-08, RV-T22) — chỉ có ở sản phẩm loại trial_pass ── */

    /** mbs | pt | class */
    @Column(name = "trial_service", length = 10)
    private String trialService;

    /** sessions | days */
    @Column(name = "trial_mode", length = 10)
    private String trialMode;

    @Column(name = "trial_units")
    private Integer trialUnits;

    @Column(name = "trial_days")
    private Integer trialDays;

    /** issue | first_use */
    @Column(name = "trial_day_basis", length = 10)
    private String trialDayBasis;

    /** Hạn dùng tính từ ngày cấp (vé theo buổi, hoặc vé "từ lần dùng đầu" chưa dùng). */
    @Column(name = "trial_valid_days")
    private Integer trialValidDays;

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
        if (status == null) status = "active";
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
