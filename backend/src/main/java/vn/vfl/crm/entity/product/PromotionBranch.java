package vn.vfl.crm.entity.product;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.tenant.Tenant;

import java.time.OffsetDateTime;

/**
 * Phạm vi CLB của một chương trình khuyến mãi (bảng {@code promotion_branches}).
 *
 * <p><strong>KHÔNG có dòng nào nghĩa là áp cho MỌI CLB trong tenant</strong> — cùng quy ước với
 * {@link PromotionProduct} cho sản phẩm. Quy ước này phải được đọc đúng: hiểu "bảng rỗng" thành
 * "không CLB nào" sẽ làm mọi chương trình chưa khai phạm vi im lặng ngừng hoạt động, và không
 * có lỗi nào xuất hiện để ai đó phát hiện ra.
 */
@Entity
@Table(name = "promotion_branches",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "promotion_id", "branch_id"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class PromotionBranch {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "promotion_id", nullable = false)
    private Promotion promotion;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "branch_id", nullable = false)
    private Branch branch;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
    }
}
