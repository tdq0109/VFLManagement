package vn.vfl.crm.service.sales.contract;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.entity.sales.Contract;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.repository.ContractRepository;
import vn.vfl.crm.repository.MembershipRepository;
import vn.vfl.crm.repository.OrderItemRepository;
import vn.vfl.crm.service.AuditService;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Đóng hợp đồng khi MỌI gói của nó đã được quyết định.
 *
 * <h2>Vì sao tách ra một lớp riêng</h2>
 *
 * Câu "hợp đồng đã hoàn tất" có hai chỗ hỏi, và trước lớp này chỉ MỘT chỗ trả lời được:
 *
 * <ul>
 *   <li>{@code ContractPaymentConfirmationService} — sau khi thu đủ và cấp gói.</li>
 *   <li>{@code MembershipActivationService.thuKichHoatLai} — sau khi ai đó sửa nguyên nhân và
 *       bấm thử lại.</li>
 * </ul>
 *
 * <p>Đường thứ hai không đóng hợp đồng. Hệ quả đo được (kiểm thử UI 25/09, F-06): HD-00006 bị
 * chặn đúng vì hồ sơ hội viên {@code blocked}; sau khi mở khoá và bấm "Thử kích hoạt lại",
 * MEM-000007 sang {@code active} nhưng hợp đồng vẫn {@code signed} với {@code completed_at}
 * rỗng — và nút "Hoàn tất hợp đồng" thì bị khoá. Hợp đồng mắc ở đó vĩnh viễn, không đường nào
 * gỡ từ giao diện.
 *
 * <p>Định nghĩa "hoàn tất" vì thế nằm ở đúng một nơi. Hai chỗ tự trả lời là hai chỗ sẽ trôi
 * khỏi nhau, và lần trôi đầu tiên đã xảy ra rồi.
 *
 * <h2>"Mọi gói đã được quyết định" nghĩa là gì (sửa đợt C — QĐ10)</h2>
 *
 * Chỉ còn {@code active} (đang dùng được) và {@code cancelled} (đã bỏ). {@code scheduled} KHÔNG
 * còn tính là xong: gói hẹn ngày nghĩa là khách chưa vào cửa được, và hợp đồng phải ở "Chờ kích
 * hoạt" ({@code awaiting_activation}) chứ không "Đã kích hoạt". Cần ít nhất MỘT gói
 * {@code active} — mọi gói đã huỷ là việc của HopDongChamDutService, không phải "kích hoạt".
 *
 * <h2>Ba đường gọi</h2>
 *
 * Kích hoạt tay / thử lại (MembershipActivationService, có người đăng nhập) và lượt quét gói hẹn
 * tới ngày (HopDongKichHoatListener nghe {@code GoiDaKichHoat}, actor {@code null} → audit hệ
 * thống, {@code completed_by} để trống).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ContractCompletionService {

    /** Trạng thái gói được coi là đã quyết định xong. */
    private static final List<String> DA_QUYET_DINH = List.of("active", "cancelled");

    private final ContractRepository contractRepository;
    private final OrderItemRepository orderItemRepository;
    private final MembershipRepository membershipRepository;
    private final AuditService auditService;

    /**
     * Đóng hợp đồng của dòng đơn này, nếu mọi gói sinh ra từ đơn đã được quyết định.
     *
     * <p>Không làm gì (và không báo lỗi) khi: không tìm thấy hợp đồng, hợp đồng không ở
     * {@code awaiting_activation} / {@code signed}, chưa cấp gói nào, còn gói chưa sống, hoặc
     * không gói nào {@code active}. Đều là tình huống bình thường của đường gọi — đây là một lời
     * <em>đề nghị</em> đóng, không phải một lệnh đòi đóng.
     *
     * @param actorUserId người thao tác; {@code null} = hệ thống (lượt quét theo lịch)
     * @return true khi hợp đồng vừa được chuyển sang {@code completed}
     */
    @Transactional
    public boolean dongNeuMoiGoiDaQuyetDinh(Long tenantId, OrderItem orderItem, Long actorUserId) {
        if (orderItem == null || orderItem.getOrder() == null) return false;
        Long orderId = orderItem.getOrder().getId();

        List<Contract> hopDong = contractRepository.findByTenantIdAndOrderId(tenantId, orderId);
        if (hopDong.isEmpty()) return false;
        Contract c = hopDong.get(0);

        /* Đóng từ `awaiting_activation` (đường chính sau QĐ10) và từ `signed` (dữ liệu trước V35 /
           hợp đồng ký khi chưa cấp gói rồi được cấp + kích hoạt tay). Từ `awaiting_payment` thì
           tiền chưa đủ; từ `completed` thì đã xong — đóng lại sẽ ghi đè `completed_at` bằng một
           mốc muộn hơn; `terminated` / `void` là điểm dừng. */
        String truoc = c.getWorkflowStatus();
        if (!ContractWorkflow.AWAITING_ACTIVATION.equals(truoc)
                && !ContractWorkflow.SIGNED.equals(truoc)) {
            return false;
        }

        boolean coGoi = false;
        boolean coSong = false;
        for (OrderItem dong : orderItemRepository.findByOrderId(orderId)) {
            for (var goi : membershipRepository
                    .findByTenantIdAndOrderItemIdOrderByInstanceNoAsc(tenantId, dong.getId())) {
                coGoi = true;
                if (!DA_QUYET_DINH.contains(goi.getStatus())) {
                    log.debug("Hợp đồng {} chưa đóng: gói {} còn ở {}",
                            c.getContractNo(), goi.getMembershipNo(), goi.getStatus());
                    return false;
                }
                if ("active".equals(goi.getStatus())) coSong = true;
            }
        }
        if (!coGoi || !coSong) return false;

        OffsetDateTime luc = OffsetDateTime.now();
        c.setWorkflowStatus(ContractWorkflow.COMPLETED);
        c.setStatus(ContractWorkflow.documentStatusFor(ContractWorkflow.COMPLETED));
        c.setCompletedAt(luc);
        c.setCompletedBy(actorUserId);
        c.setUpdatedBy(actorUserId);
        contractRepository.save(c);

        if (actorUserId == null) {
            // Lượt quét theo lịch: không có người đăng nhập, ghi theo tenant của chính hợp đồng.
            auditService.logHeThong(tenantId, "Contract", c.getId(), "COMPLETE_AFTER_ACTIVATION",
                    truoc, "orderId=" + orderId);
        } else {
            auditService.log("Contract", c.getId(), "COMPLETE_AFTER_ACTIVATION",
                    truoc, "orderId=" + orderId);
        }
        log.info("Hợp đồng {} Đã kích hoạt sau khi mọi gói đã sống", c.getContractNo());
        return true;
    }
}
