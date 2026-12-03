package vn.vfl.crm.service.pos;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;
import vn.vfl.crm.exception.ProblemException;

import java.time.ZonedDateTime;

/**
 * Gắn phiếu thu / phiếu chi vào ca thu ngân (SRS PAY-15: "mọi phiếu thu gắn ca đang mở; chặn thu
 * khi chưa mở ca").
 *
 * <p>Luật cho phiếu lập ở NGOÀI quầy (màn Hợp đồng, luồng Lead, API thanh toán):
 * <ul>
 *   <li>Phiếu thu TIỀN MẶT bắt buộc vào ca đang mở của két chính tại CLB của đơn. V73: trong giờ làm việc
 *       hệ thống tự mở ca; ngoài giờ thì không thu tiền mặt được.</li>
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

    private final CashSessionAutomation automation;

    public GanCaThuNgan(CashSessionAutomation automation) {
        this.automation = automation;
    }

    /**
     * Gắn phiếu vừa lập ngoài quầy theo luật ở trên. Gọi sau khi phiếu đã được ghi (flush).
     *
     * <p>V73: the session must belong to today (club time). A session left open from an earlier day is closed
     * automatically first, otherwise today's money would land on that old day in the reports. With no open
     * session, today's automatic session is opened when inside the working hours.
     */
    public void ganPhieuMoi(long tenantId, long branchId, long paymentId, String method, String direction) {
        if (!"cash".equals(method)) return;
        automation.lockBranch(tenantId, branchId);
        CashSessionAutomation.Session ca = automation.openSession(tenantId, branchId);
        ZonedDateTime now = ZonedDateTime.now(automation.zoneOf(tenantId, branchId));
        if (ca != null && ca.businessDate().isBefore(now.toLocalDate())) {
            automation.closeAutomatically(tenantId, ca, CashSessionAutomation.STALE_NOTE);
            ca = null;
        }
        if (ca == null) {
            if ("refund".equals(direction)) return;
            if (!automation.withinHours(now.toLocalTime())) {
                throw ProblemException.conflict("Ngoài giờ thu tiền mặt (" + automation.openAt() + "–"
                        + automation.closeAt() + "): ca thu ngân đã đóng. Chọn chuyển khoản / thẻ, hoặc thu trong giờ.");
            }
            if (automation.dayClosed(tenantId, branchId, now.toLocalDate())) {
                throw ProblemException.conflict("Ngày " + now.toLocalDate() + " của CLB đã chốt, không thu tiền mặt "
                        + "được nữa. Chọn chuyển khoản / thẻ.");
            }
            ganVaoCa(tenantId, paymentId, automation.openAutomatically(tenantId, branchId, now.toLocalDate()));
            return;
        }
        ganVaoCa(tenantId, paymentId, ca.id());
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
