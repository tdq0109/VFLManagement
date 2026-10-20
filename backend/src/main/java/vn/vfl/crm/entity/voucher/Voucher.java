package vn.vfl.crm.entity.voucher;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.tenant.Tenant;

import java.time.OffsetDateTime;

/**
 * Một mã voucher lẻ (bảng {@code vouchers}), chỉ có với đợt {@code kind = 'unique'}.
 *
 * Mỗi mã tiêu đúng một lần: ràng buộc thật nằm ở chỉ mục
 * {@code ux_vr_mot_ma_mot_lan} trên {@code voucher_redemptions}, còn
 * {@code status} ở đây là bản sao để đọc và lọc cho nhanh.
 *
 * {@code customer} có giá trị = mã phát đích danh cho khách đó, người khác
 * không tiêu được. Bỏ trống = ai cầm mã cũng tiêu được.
 *
 * "Hết hạn" KHÔNG phải một status: nó suy từ ngày của đợt, lưu thêm thì có ngày
 * lệch nhau giữa hai chỗ.
 */
@Entity
@Table(name = "vouchers",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "code"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class Voucher {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "campaign_id", nullable = false)
    private VoucherCampaign campaign;

    @Column(name = "code", nullable = false, length = 40)
    private String code;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id")
    private Customer customer;

    /** issued | used | revoked | expired — khớp ck_vouchers_status. */
    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "issued_at", nullable = false)
    private OffsetDateTime issuedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "issued_by")
    private User issuedBy;

    @Column(name = "used_at")
    private OffsetDateTime usedAt;

    @Column(name = "revoked_at")
    private OffsetDateTime revokedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "revoked_by")
    private User revokedBy;

    @Column(name = "revoke_reason", columnDefinition = "text")
    private String revokeReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = OffsetDateTime.now();
        /* Tích hợp đợt C: mặc định cũ "active" trái ck_vouchers_status (issued|used|revoked|expired)
           nên mọi đường phát mã quên đặt trạng thái đều 500 (c_donhang gặp ở lệnh phát mã lẻ). */
        if (status == null) status = "issued";
        if (issuedAt == null) issuedAt = OffsetDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
