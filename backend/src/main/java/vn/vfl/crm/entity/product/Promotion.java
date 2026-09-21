package vn.vfl.crm.entity.product;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.tenant.Tenant;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * Chương trình khuyến mãi của màn Sản phẩm (bảng {@code promotions}).
 *
 * Giảm theo phần trăm (0–100) hoặc theo số tiền VND, chạy trong khoảng ngày
 * {@code startsOn..endsOn}. Không có dòng {@link PromotionProduct} nào nghĩa là
 * áp cho MỌI sản phẩm — đúng quy ước {@code sanPhamIds} rỗng của frontend.
 */
@Entity
@Table(name = "promotions",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "code"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class Promotion {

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

    /** percent | amount */
    @Column(name = "discount_kind", nullable = false, length = 20)
    private String discountKind;

    /** percent: 0–100. amount: số tiền VND. */
    @Column(name = "discount_value", nullable = false, precision = 18, scale = 4)
    private BigDecimal discountValue;

    @Column(name = "starts_on", nullable = false)
    private LocalDate startsOn;

    @Column(name = "ends_on", nullable = false)
    private LocalDate endsOn;

    @Column(name = "is_active", nullable = false)
    private Boolean isActive;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = OffsetDateTime.now();
        if (isActive == null) isActive = true;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
