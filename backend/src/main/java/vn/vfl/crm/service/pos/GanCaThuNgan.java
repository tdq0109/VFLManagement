package vn.vfl.crm.service.pos;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;
import vn.vfl.crm.exception.ProblemException;

import java.util.List;

/**
 * Gắn phiếu thu / phiếu chi vào ca thu ngân (SRS PAY-15: "mọi phiếu thu gắn ca đang mở; chặn thu
 * khi chưa mở ca").
 *
 * <p>Luật cho phiếu lập ở NGOÀI quầy (màn Hợp đồng, luồng Lead, API thanh toán):
 * <ul>
 *   <li>Phiếu thu TIỀN MẶT bắt buộc vào ca đang mở của két chính tại CLB của đơn. CLB chưa mở ca thì
 *       không thu tiền mặt được — tiền mặt phải vào két, và két phải có người giữ.</li>
 *   <li>Phiếu chi tiền mặt (hoàn) gắn vào ca nếu CLB đang có ca mở; chưa có ca thì để trống (luồng
 *       hoàn tiền có duyệt làm ở đợt C).</li>
 *   <li>Chuyển khoản / thẻ không qua két nên không gắn ca.</li>
 * </ul>
 * Phiếu bán tại quầy luôn gắn đúng ca của người bán (xem {@link CaThuNganService#banHang}).
 *
 * <p>Ghi bằng SQL thẳng vào {@code payments.cash_session_id} (V28), không qua entity Payment, nên
 * không đổi ánh xạ JPA của bảng payments. Trigger {@code crm_guard_cash_day} chặn gắn vào ca đã
 * đóng hoặc ngày đã chốt.
 */
@Component
public class GanCaThuNgan {

    @PersistenceContext
    private EntityManager em;

    /** Gắn phiếu vừa lập ngoài quầy theo luật ở trên. Gọi sau khi phiếu đã được ghi (flush). */
    public void ganPhieuMoi(long tenantId, long branchId, long paymentId, String method, String direction) {
        if (!"cash".equals(method)) return;
        List<?> ca = em.createNativeQuery("""
                        select id from cash_sessions
                         where tenant_id = :t and branch_id = :b and register_code = :k and status = 'open'
                         for share
                        """)
                .setParameter("t", tenantId).setParameter("b", branchId)
                .setParameter("k", CaThuNganService.KET_MAC_DINH)
                .getResultList();
        if (ca.isEmpty()) {
            if ("refund".equals(direction)) return;
            throw ProblemException.conflict("CLB chưa mở ca thu ngân. Thu tiền mặt phải vào két: mở ca ở màn "
                    + "Bán vé ngày tại quầy trước, hoặc chọn chuyển khoản / thẻ.");
        }
        ganVaoCa(tenantId, paymentId, ((Number) ca.getFirst()).longValue());
    }

    /** Gắn một phiếu vào một ca cụ thể. */
    public void ganVaoCa(long tenantId, long paymentId, long caId) {
        try {
            em.createNativeQuery("update payments set cash_session_id = :c where tenant_id = :t and id = :p")
                    .setParameter("c", caId).setParameter("t", tenantId).setParameter("p", paymentId)
                    .executeUpdate();
        } catch (RuntimeException e) {
            throw CaThuNganService.doiLoiDb(e);
        }
    }
}
