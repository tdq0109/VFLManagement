package vn.vfl.crm.entity.voucher;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.product.Product;
import vn.vfl.crm.entity.tenant.Tenant;

import java.time.OffsetDateTime;

/**
 * Phạm vi sản phẩm của một đợt voucher. Đợt KHÔNG có dòng nào ở đây = áp cho
 * mọi sản phẩm — cùng quy ước với {@code promotion_products} của khuyến mãi.
 */
@Entity
@Table(name = "voucher_campaign_products",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "campaign_id", "product_id"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class VoucherCampaignProduct {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "campaign_id", nullable = false)
    private VoucherCampaign campaign;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
    }
}
