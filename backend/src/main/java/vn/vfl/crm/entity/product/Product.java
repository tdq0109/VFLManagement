package vn.vfl.crm.entity.product;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.tenant.Tenant;

import java.time.OffsetDateTime;

@Entity
@Table(name = "products",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "code"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @Column(name = "code", nullable = false, length = 40)
    private String code;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Column(name = "product_type", nullable = false, length = 30)
    private String productType;

    @Column(name = "revenue_category", nullable = false, length = 20)
    private String revenueCategory;

    /** Mô tả ngắn hiện trên màn Sản phẩm. */
    @Column(name = "description", columnDefinition = "text")
    private String description;

    /** gym | class | gym_class — chỉ thẻ hội viên (ck_products_phan_loai_dung_loai). */
    @Column(name = "training_mode", length = 20)
    private String trainingMode;

    /** pt_1_1 | pt_1_2 | pt_smart | pt_promo — chỉ gói PT. */
    @Column(name = "pt_group", length = 20)
    private String ptGroup;

    @Column(name = "is_active", nullable = false)
    private Boolean isActive;

    /** PRD-01 "có cần hợp đồng" (V36). Phí dịch vụ và vé trải nghiệm luôn false (ck_products_requires_contract). */
    @Column(name = "requires_contract", nullable = false)
    private Boolean requiresContract;

    /** Phí dịch vụ dùng cho: freeze | transfer | extension (V37). Mỗi loại một sản phẩm đang bán. */
    @Column(name = "service_fee_kind", length = 20)
    private String serviceFeeKind;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = OffsetDateTime.now();
        if (isActive == null) isActive = true;
        if (requiresContract == null) requiresContract = false;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
