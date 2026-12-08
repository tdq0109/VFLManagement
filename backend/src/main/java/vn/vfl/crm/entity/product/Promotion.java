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
 * Giảm theo phần trăm (0–100), theo số tiền VND, hoặc chỉ tặng kèm ({@code gift}, V48) — và mọi kiểu
 * đều có thể kèm quà: tháng / buổi PT / vật phẩm. Chạy trong khoảng ngày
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

    /** {@code percent} | {@code amount} | {@code gift} — ck_promotions_kind (V6, V48). */
    @Column(name = "discount_kind", nullable = false, length = 20)
    private String discountKind;

    /** percent: 0–100 (20 = 20%). amount: số tiền VND. ck_promotions_value (V6). */
    @Column(name = "discount_value", nullable = false, precision = 18, scale = 4)
    private BigDecimal discountValue;

    /** V48: tháng tặng thêm cho mỗi gói hội viên / PT trong phạm vi. 0 = không tặng. */
    @Column(name = "gift_months", nullable = false)
    private Integer giftMonths;

    /** V80: gift days added to every membership / PT / class package in scope. 0 = none. */
    @Column(name = "gift_days", nullable = false)
    private Integer giftDays;

    /** V48: buổi PT tặng thêm cho mỗi gói PT trong phạm vi. 0 = không tặng. */
    @Column(name = "gift_sessions", nullable = false)
    private Integer giftSessions;

    /** V48: vật phẩm tặng kèm (chữ tự do). null = không tặng. */
    @Column(name = "gift_item", length = 200)
    private String giftItem;

    @Column(name = "starts_on", nullable = false)
    private LocalDate startsOn;

    @Column(name = "ends_on", nullable = false)
    private LocalDate endsOn;

    /**
     * Trạng thái vòng đời: {@code draft} | {@code active} | {@code paused} | {@code archived}.
     *
     * <p>{@link #isActive} phải luôn đồng nghĩa với {@code status = "active"} —
     * {@code ck_promotions_status_active} ở V8 bắt buộc điều đó, nên hai trường này không thể
     * lệch nhau dù code quên. Dùng {@link #datTrangThai} để đổi cả hai cùng lúc.
     *
     * <p>Vì sao cần {@code draft} bên cạnh {@code is_active}: chỉ bản nháp CHƯA TỪNG được dùng
     * mới được xoá. Một chương trình đã áp lên hợp đồng chỉ được chuyển sang {@code paused} /
     * {@code archived}; xoá nó sẽ phá snapshot tiền của hợp đồng đã ký.
     */
    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "is_active", nullable = false)
    private Boolean isActive;

    /** D10: phạm vi loại hợp đồng khai báo tường minh. Gia hạn KHÔNG mặc định được áp. */
    @Column(name = "applies_new", nullable = false)
    private Boolean appliesNew;

    @Column(name = "applies_renew", nullable = false)
    private Boolean appliesRenew;

    @Column(name = "applies_extension", nullable = false)
    private Boolean appliesExtension;

    @Column(name = "created_by")
    private Long createdBy;

    @Column(name = "updated_by")
    private Long updatedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    /**
     * Đổi trạng thái và giữ {@code isActive} đồng bộ.
     *
     * <p>Đây là đường DUY NHẤT nên dùng để đổi trạng thái. Đặt thẳng một trong hai trường sẽ
     * bị {@code ck_promotions_status_active} từ chối lúc flush, mà lỗi ràng buộc DB thì khó
     * lần ra hơn nhiều so với việc gọi đúng hàm ngay từ đầu.
     */
    public void datTrangThai(String trangThai) {
        this.status = trangThai;
        this.isActive = "active".equals(trangThai);
    }

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = OffsetDateTime.now();
        dongBoTrangThai();
        if (giftMonths == null) giftMonths = 0;
        if (giftSessions == null) giftSessions = 0;
        if (giftDays == null) giftDays = 0;
        if (appliesNew == null) appliesNew = true;
        if (appliesRenew == null) appliesRenew = true;
        /* D10: "không mặc định áp Gia hạn". Mặc định FALSE là một quyết định, không phải một
           chỗ chưa làm xong. */
        if (appliesExtension == null) appliesExtension = false;
    }

    /**
     * Bù trạng thái khi chỉ một trong hai trường được đặt.
     *
     * <p>CRUD khuyến mãi của nhánh tdq0109 chỉ biết {@code isActive}; V8 thêm {@code status}.
     * Thay vì đi sửa mọi chỗ gọi, chỗ nào chỉ đặt một trường thì trường kia được suy ra ở đây.
     * Đặt cả hai và mâu thuẫn nhau thì DB từ chối — đúng như mong muốn.
     */
    private void dongBoTrangThai() {
        if (status == null && isActive == null) {
            status = "active";
            isActive = true;
        } else if (status == null) {
            status = Boolean.TRUE.equals(isActive) ? "active" : "paused";
        } else if (isActive == null) {
            isActive = "active".equals(status);
        }
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
        if (giftMonths == null) giftMonths = 0;
        if (giftSessions == null) giftSessions = 0;
        if (giftDays == null) giftDays = 0;
        dongBoTrangThai();
    }
}
