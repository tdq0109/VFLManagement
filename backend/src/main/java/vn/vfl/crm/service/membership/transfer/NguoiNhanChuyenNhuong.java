package vn.vfl.crm.service.membership.transfer;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;
import vn.vfl.crm.exception.PolicyViolationException;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Ai được NHẬN một chỗ trong gói qua chuyển nhượng (P05, chốt 25/09).
 *
 * <p>Người nhận là <b>người mới</b> (chưa từng có gói) hoặc <b>hội viên đã hết hạn gói</b>.
 * Người đang giữ một gói còn hiệu lực thì không: họ đã là hội viên đang tập, và chuyển thêm một
 * gói cho họ là bán chồng gói qua đường chuyển nhượng.
 *
 * <p>"Còn hiệu lực" = đang ngồi một chỗ chưa đóng trên gói ở {@code pending} (đã bán, chờ kích
 * hoạt), {@code active}, {@code frozen} (bảo lưu vẫn là gói của họ) hoặc {@code scheduled} (hẹn
 * ngày), và gói chưa quá {@code valid_until}. Gói {@code expired}/{@code cancelled}/
 * {@code exhausted} không tính.
 *
 * <p>Kiểm ở CẢ lúc gửi yêu cầu (báo sớm cho người lập) lẫn lúc áp dụng (giữa hai lúc người nhận
 * có thể đã mua gói khác).
 */
@Component
public class NguoiNhanChuyenNhuong {

    @PersistenceContext
    private EntityManager em;

    /**
     * @throws PolicyViolationException {@code TRANSFER_RECIPIENT_HAS_ACTIVE_PACKAGE} khi người
     *         nhận đang giữ một gói còn hiệu lực
     */
    public void kiemDuDieuKien(Long tenantId, Long customerId, OffsetDateTime at) {
        @SuppressWarnings("unchecked")
        List<String> goi = em.createNativeQuery("""
                SELECT m.membership_no
                  FROM membership_participants p
                  JOIN memberships m ON m.id = p.membership_id AND m.tenant_id = p.tenant_id
                 WHERE p.tenant_id = :t
                   AND p.customer_id = :c
                   AND (p.valid_until IS NULL OR p.valid_until > :at)
                   AND m.status IN ('pending', 'active', 'frozen', 'scheduled')
                   AND (m.valid_until IS NULL OR m.valid_until > :at)
                 ORDER BY m.id
                 LIMIT 1
                """)
                .setParameter("t", tenantId)
                .setParameter("c", customerId)
                .setParameter("at", at)
                .getResultList();
        if (!goi.isEmpty()) {
            throw new PolicyViolationException("TRANSFER_RECIPIENT_HAS_ACTIVE_PACKAGE",
                    "Người nhận đang có gói còn hiệu lực (" + goi.get(0) + "). Chỉ chuyển nhượng cho "
                            + "người mới hoặc hội viên đã hết hạn gói.");
        }
    }
}
