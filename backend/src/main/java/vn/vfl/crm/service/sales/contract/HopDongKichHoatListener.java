package vn.vfl.crm.service.sales.contract;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.repository.OrderItemRepository;
import vn.vfl.crm.service.tien.GoiDaKichHoat;

/**
 * ORD-02 / AC-107: gói hẹn ngày tới ngày → hợp đồng "Chờ kích hoạt" sang "Đã kích hoạt".
 *
 * <h2>Vì sao cần lớp này</h2>
 *
 * Lượt quét {@code MembershipScheduleService.kichHoatDenHan} chuyển gói {@code scheduled} →
 * {@code active} mà KHÔNG đi qua MembershipActivationService — đường duy nhất trước đây gọi
 * ContractCompletionService. Hệ quả: gói đã sống nhưng hợp đồng đứng mãi ở "Chờ kích hoạt". Lượt
 * quét phát sự kiện {@link GoiDaKichHoat} (điểm móc đợt C); lớp này nghe và đề nghị đóng hợp đồng
 * qua đúng một định nghĩa "kích hoạt xong" (ContractCompletionService).
 *
 * <h2>Đồng bộ, cùng transaction của gói</h2>
 *
 * {@code @EventListener} thường (không phải {@code @TransactionalEventListener}): gói sang
 * {@code active} và hợp đồng sang {@code completed} cùng commit hoặc cùng lùi — không có khe nào
 * để màn Hợp đồng và màn Hội viên nói hai chuyện. Người thực hiện là HỆ THỐNG: {@code completed_by}
 * để trống, audit ghi qua {@code logHeThong}.
 *
 * <p>Đặt lại GUC {@code crm.tenant_id} theo tenant của sự kiện trước khi đọc: lượt quét chạy ngoài
 * TenantContextAspect (không có người đăng nhập), và RLS sẽ trả rỗng nếu GUC trống.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class HopDongKichHoatListener {

    private final OrderItemRepository orderItemRepository;
    private final ContractCompletionService completionService;

    @PersistenceContext
    private EntityManager em;

    @EventListener
    @Transactional
    public void khiGoiDaKichHoat(GoiDaKichHoat suKien) {
        if (suKien == null || suKien.tenantId() == null || suKien.orderItemId() == null) return;
        em.createNativeQuery("SELECT set_config('crm.tenant_id', :t, true)")
                .setParameter("t", String.valueOf(suKien.tenantId()))
                .getSingleResult();
        orderItemRepository.findByTenantIdAndId(suKien.tenantId(), suKien.orderItemId())
                .ifPresent(dong -> {
                    boolean daDong = completionService.dongNeuMoiGoiDaQuyetDinh(
                            suKien.tenantId(), dong, null);
                    if (daDong) {
                        log.info("Gói {} tới ngày → hợp đồng của dòng đơn {} Đã kích hoạt",
                                suKien.membershipId(), suKien.orderItemId());
                    }
                });
    }
}
