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
import java.util.Map;

/**
 * CRM-12 / MEM-10 — hợp đồng "Đã chấm dứt" khi huỷ gói. ĐIỂM MÓC đợt C: thân lớp do <b>c_hopdong</b>
 * viết (trạng thái hợp đồng là của c_hopdong); <b>c_goi</b> gọi khi áp dụng huỷ gói / huỷ gói PT,
 * trong cùng transaction. Chữ ký do giám sát chốt.
 *
 * <p>Luật (giám sát chốt, xem PHAN_CONG.md, G8): chỉ chấm dứt khi MỌI gói sinh từ đơn đã
 * {@code cancelled}; huỷ một gói trong combo không chấm dứt hợp đồng. Chấm dứt = workflow_status
 * 'terminated', status 'terminated', terminated_at/by/reason; giữ completed_at nếu đã có (hợp đồng
 * đã từng kích hoạt — mốc đó là sự thật lịch sử, không xoá). Gọi lại không đổi gì.
 *
 * <h2>Từ trạng thái nào</h2>
 *
 * Chỉ từ hợp đồng đã ký trở đi ({@code signed | awaiting_activation | completed}): gói chỉ sinh
 * từ hợp đồng đã phát hành (QĐ10) và huỷ gói là nghiệp vụ SAU bán. Hợp đồng {@code issued} có gói
 * bị huỷ vẫn chưa ký — không có gì để "chấm dứt"; {@code ck_contracts_workflow_pair} cũng chỉ cho
 * {@code terminated} đi với chứng từ {@code terminated}.
 *
 * <h2>Khoá</h2>
 *
 * Nạp hợp đồng bằng {@code khoaDeGhi} (PESSIMISTIC_WRITE): hai yêu cầu huỷ hai gói cuối của cùng
 * một combo áp dụng song song sẽ xếp hàng, và lượt sau đọc được {@code terminated} → trả false.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class HopDongChamDutService {

    /** Hợp đồng ở các trạng thái này mới chấm dứt được. */
    private static final List<String> TU_TRANG_THAI = List.of(
            ContractWorkflow.SIGNED, ContractWorkflow.AWAITING_ACTIVATION, ContractWorkflow.COMPLETED);

    private final ContractRepository contractRepository;
    private final OrderItemRepository orderItemRepository;
    private final MembershipRepository membershipRepository;
    private final AuditService auditService;

    /**
     * @param actorUserId người áp dụng huỷ gói
     * @param lyDo        lý do huỷ gói (bắt buộc, ghi vào termination_reason)
     * @return true nếu lần gọi này vừa chuyển hợp đồng sang Đã chấm dứt
     */
    @Transactional
    public boolean chamDutNeuMoiGoiDaHuy(Long tenantId, Long orderId, Long actorUserId, String lyDo) {
        if (tenantId == null || orderId == null) return false;

        List<Contract> ds = contractRepository.findByTenantIdAndOrderId(tenantId, orderId);
        if (ds.isEmpty()) return false;
        Contract c = contractRepository.khoaDeGhi(tenantId, ds.get(0).getId()).orElse(null);
        if (c == null) return false;

        String truoc = c.getWorkflowStatus();
        // Đã chấm dứt rồi → gọi lại không đổi gì (idempotent).
        if (ContractWorkflow.TERMINATED.equals(truoc)) return false;
        if (!TU_TRANG_THAI.contains(truoc)) {
            log.debug("Hợp đồng {} ở {} — không chấm dứt", c.getContractNo(), truoc);
            return false;
        }

        int soGoi = 0;
        for (OrderItem dong : orderItemRepository.findByOrderId(orderId)) {
            for (var goi : membershipRepository
                    .findByTenantIdAndOrderItemIdOrderByInstanceNoAsc(tenantId, dong.getId())) {
                soGoi++;
                if (!"cancelled".equals(goi.getStatus())) {
                    // G8: còn một gói chưa huỷ (combo huỷ một phần) → hợp đồng giữ nguyên.
                    return false;
                }
            }
        }
        if (soGoi == 0) return false;

        String lyDoGhi = lyDo == null || lyDo.isBlank() ? "Huỷ toàn bộ gói của hợp đồng" : lyDo.trim();
        OffsetDateTime luc = OffsetDateTime.now();
        c.setWorkflowStatus(ContractWorkflow.TERMINATED);
        c.setStatus(ContractWorkflow.documentStatusFor(ContractWorkflow.TERMINATED));
        c.setTerminatedAt(luc);
        c.setTerminatedBy(actorUserId);
        c.setTerminationReason(lyDoGhi);
        c.setUpdatedBy(actorUserId);
        contractRepository.save(c);

        Map<String, String> sau = Map.of("workflowStatus", ContractWorkflow.TERMINATED,
                "orderId", String.valueOf(orderId), "lyDo", lyDoGhi);
        if (actorUserId == null) {
            auditService.logHeThong(tenantId, "Contract", c.getId(), "TERMINATE", truoc, sau);
        } else {
            auditService.log("Contract", c.getId(), "TERMINATE", truoc, sau);
        }
        log.info("Hợp đồng {} Đã chấm dứt: mọi gói đã huỷ ({})", c.getContractNo(), lyDoGhi);
        return true;
    }
}
