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
 * <h2>"Mọi gói đã được quyết định" nghĩa là gì</h2>
 *
 * {@code active} (đang dùng được), {@code scheduled} (đã chốt, chờ tới ngày) và
 * {@code cancelled} (đã bỏ) đều là quyết định xong. {@code pending} thì chưa — và một hợp đồng
 * còn gói {@code pending} KHÔNG được mang trạng thái hoàn tất, vì đó chính là sự lệch giữa hai
 * màn mà đợt này sửa.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ContractCompletionService {

    /** Trạng thái gói được coi là đã quyết định xong. */
    private static final List<String> DA_QUYET_DINH = List.of("active", "scheduled", "cancelled");

    private final ContractRepository contractRepository;
    private final OrderItemRepository orderItemRepository;
    private final MembershipRepository membershipRepository;
    private final AuditService auditService;

    /**
     * Đóng hợp đồng của dòng đơn này, nếu mọi gói sinh ra từ đơn đã được quyết định.
     *
     * <p>Không làm gì (và không báo lỗi) khi: không tìm thấy hợp đồng, hợp đồng chưa ở
     * {@code signed}, hoặc còn gói {@code pending}. Cả ba đều là tình huống bình thường của
     * đường gọi — đây là một lời <em>đề nghị</em> đóng, không phải một lệnh đòi đóng.
     *
     * @return true khi hợp đồng vừa được chuyển sang {@code completed}
     */
    @Transactional
    public boolean dongNeuMoiGoiDaQuyetDinh(Long tenantId, OrderItem orderItem, Long actorUserId) {
        if (orderItem == null || orderItem.getOrder() == null) return false;
        Long orderId = orderItem.getOrder().getId();

        List<Contract> hopDong = contractRepository.findByTenantIdAndOrderId(tenantId, orderId);
        if (hopDong.isEmpty()) return false;
        Contract c = hopDong.get(0);

        /* Chỉ đóng từ `signed`. Từ `awaiting_payment` thì tiền chưa đủ, và từ `completed` thì
           đã xong — đóng lại sẽ ghi đè `completed_at` bằng một mốc muộn hơn. */
        if (!ContractWorkflow.SIGNED.equals(c.getWorkflowStatus())) return false;

        for (OrderItem dong : orderItemRepository.findByOrderId(orderId)) {
            for (var goi : membershipRepository
                    .findByTenantIdAndOrderItemIdOrderByInstanceNoAsc(tenantId, dong.getId())) {
                if (!DA_QUYET_DINH.contains(goi.getStatus())) {
                    log.debug("Hợp đồng {} chưa đóng: gói {} còn ở {}",
                            c.getContractNo(), goi.getMembershipNo(), goi.getStatus());
                    return false;
                }
            }
        }

        OffsetDateTime luc = OffsetDateTime.now();
        c.setWorkflowStatus(ContractWorkflow.COMPLETED);
        c.setStatus(ContractWorkflow.documentStatusFor(ContractWorkflow.COMPLETED));
        c.setCompletedAt(luc);
        c.setCompletedBy(actorUserId);
        c.setUpdatedBy(actorUserId);
        contractRepository.save(c);

        auditService.log("Contract", c.getId(), "COMPLETE_AFTER_ACTIVATION",
                ContractWorkflow.SIGNED, "orderId=" + orderId);
        log.info("Hợp đồng {} hoàn tất sau khi mọi gói đã được kích hoạt", c.getContractNo());
        return true;
    }
}
