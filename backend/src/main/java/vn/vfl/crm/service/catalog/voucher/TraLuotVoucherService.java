package vn.vfl.crm.service.catalog.voucher;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.service.AuditService;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * PAY-10 / ORD-03 — trả lại lượt voucher khi đơn bị huỷ lúc CHƯA có khoản thu xác nhận.
 * ĐIỂM MÓC đợt C: thân lớp do <b>c_donhang</b> viết; chữ ký do giám sát chốt.
 *
 * <p>Đã gọi sẵn ở: HopDongCommandService (lệnh huỷ hợp đồng), HuyDonNhapService (job tự huỷ đơn nháp),
 * OrderService.cancelOrder. Gọi trong cùng transaction với lệnh huỷ. Phải idempotent: gọi lại không đảo
 * lần hai.
 *
 * <h2>Đảo, không xoá</h2>
 * Lượt tiêu ({@code voucher_redemptions}) giữ nguyên, chỉ đóng dấu {@code reversed_at/by/reason} (V35).
 * Sổ lượt dùng vẫn đọc được "mã này từng gắn với đơn X rồi được trả", và chỉ mục
 * {@code ux_voucher_redemptions_voucher} (chỉ tính lượt CHƯA đảo) cho mã lẻ được tiêu lại cho đơn khác.
 * Mọi chỗ đếm lượt / cộng giảm đều bỏ lượt đã đảo.
 *
 * <h2>Đơn đã có thu thì không trả</h2>
 * RV-Q99: "đơn đã thu rồi hủy/hoàn thì voucher coi như đã dùng". Kiểm lại ở đây chứ không tin bên gọi:
 * job và lệnh huỷ hợp đồng đều đã chặn đơn có thu, nhưng một đường gọi mới về sau không được vô tình trả
 * lượt cho đơn đã cầm tiền.
 */
@Service
public class TraLuotVoucherService {

    @PersistenceContext
    private EntityManager em;

    private final AuditService auditService;

    public TraLuotVoucherService(AuditService auditService) {
        this.auditService = auditService;
    }

    /**
     * @param actorUserId null khi hệ thống (job) huỷ
     * @return số lượt đã đảo trong lần gọi này
     */
    /* KHÔNG gắn @Transactional: luôn chạy trong transaction của lệnh huỷ (người dùng hoặc job). Gắn
       nó thì TenantContextAspect chặn lời gọi từ job tự huỷ đơn nháp — job không có người đăng nhập. */
    public int traLuotChoDon(Long tenantId, Long orderId, String lyDo, Long actorUserId) {
        if (tenantId == null || orderId == null) return 0;

        Number daThu = (Number) em.createNativeQuery("""
                        select count(*) from payments
                         where tenant_id = :t and order_id = :o and direction = 'receipt' and status = 'confirmed'
                        """)
                .setParameter("t", tenantId).setParameter("o", orderId).getSingleResult();
        if (daThu.longValue() > 0) return 0;

        /* Khoá các lượt chưa đảo của đơn: hai lệnh huỷ chạy cùng lúc (người bấm + job) xếp hàng ở đây,
           lệnh sau thấy danh sách rỗng và trả 0 — đó là tính idempotent. */
        @SuppressWarnings("unchecked")
        List<Object[]> luot = em.createNativeQuery("""
                        select id, voucher_id, campaign_id from voucher_redemptions
                         where tenant_id = :t and order_id = :o and reversed_at is null
                         order by id
                         for update
                        """)
                .setParameter("t", tenantId).setParameter("o", orderId).getResultList();
        if (luot.isEmpty()) return 0;

        String ld = lyDo == null || lyDo.isBlank() ? "Huỷ đơn chưa thu tiền" : lyDo.trim();
        if (ld.length() > 500) ld = ld.substring(0, 500);

        for (Object[] r : luot) {
            long id = ((Number) r[0]).longValue();
            em.createNativeQuery("""
                            update voucher_redemptions
                               set reversed_at = now(), reversed_by = cast(nullif(:u, 0) as bigint), reverse_reason = :ld
                             where tenant_id = :t and id = :id and reversed_at is null
                            """)
                    .setParameter("u", actorUserId == null ? 0L : actorUserId)
                    .setParameter("ld", ld).setParameter("t", tenantId).setParameter("id", id)
                    .executeUpdate();
            if (r[1] != null) {
                /* Mã lẻ về "chưa dùng". Chỉ đổi mã đang `used` — mã đã thu hồi / hết hạn giữ nguyên. */
                em.createNativeQuery("""
                                update vouchers set status = 'issued', used_at = null, updated_at = now()
                                 where tenant_id = :t and id = :v and status = 'used'
                                """)
                        .setParameter("t", tenantId).setParameter("v", ((Number) r[1]).longValue())
                        .executeUpdate();
            }
            Map<String, Object> sau = Map.of("donHang", orderId, "lyDo", ld,
                    "maVoucher", r[1] == null ? "" : String.valueOf(r[1]));
            if (actorUserId == null) {
                auditService.logHeThong(tenantId, "VoucherRedemption", id, "VOUCHER_RETURN", null, sau);
            } else {
                auditService.log("VoucherRedemption", id, "VOUCHER_RETURN", null, sau);
            }
        }
        em.flush();
        return luot.size();
    }

    /**
     * Tổng giảm của các lượt voucher CHƯA đảo đã tiêu cho đơn — phần chiếm trần 30% (PAY-02) dù
     * voucher không trừ vào giá hợp đồng (giả định G11).
     */
    @Transactional(readOnly = true)
    public BigDecimal giamDaTieu(Long tenantId, Long orderId) {
        if (tenantId == null || orderId == null) return BigDecimal.ZERO;
        Object v = em.createNativeQuery("""
                        select coalesce(sum(discount_amount), 0) from voucher_redemptions
                         where tenant_id = :t and order_id = :o and reversed_at is null
                        """)
                .setParameter("t", tenantId).setParameter("o", orderId).getSingleResult();
        return v == null ? BigDecimal.ZERO : new BigDecimal(v.toString());
    }
}
