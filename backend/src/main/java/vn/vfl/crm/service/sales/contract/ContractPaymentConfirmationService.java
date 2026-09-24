package vn.vfl.crm.service.sales.contract;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.membership.GrantRequest;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.sales.Contract;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.sales.Payment;
import vn.vfl.crm.exception.FieldValidationException;
import vn.vfl.crm.exception.ResourceNotFoundException;
import vn.vfl.crm.exception.StateConflictException;
import vn.vfl.crm.repository.ContractRepository;
import vn.vfl.crm.repository.OrderItemRepository;
import vn.vfl.crm.repository.PaymentRepository;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.crm.LeadService;
import vn.vfl.crm.service.membership.MembershipGrantService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Nút "Xác nhận đã thanh toán" trên màn hợp đồng.
 *
 * <h2>Một lệnh, không phải bốn</h2>
 *
 * Quy trình đầy đủ ở FL07 có bốn bước (confirm-sale → issue → sign → complete). Chủ dự án chốt
 * một nút: xác nhận đã thanh toán <em>là xong</em>. Lớp này gộp phần còn lại của quy trình vào
 * một transaction — xác nhận tiền, cấp gói, đặt mốc Won, đóng hợp đồng — chứ KHÔNG bỏ bước
 * nào trong số đó. Bốn bước vẫn tồn tại trong dữ liệu để đối soát; chỉ giao diện là một nút.
 *
 * <h2>Ai bấm được</h2>
 *
 * Quyền là {@code PAYMENT_CONFIRM}, kiểm <strong>tại CLB bán</strong>. Chủ dự án chốt Sale và
 * PT được chủ động xác nhận, nên hai vai trò đó được CẤP mã này trong
 * {@code tools/demo_role_grants.sql}.
 *
 * <p>Cách làm đó khác hẳn việc bỏ kiểm quyền: mã quyền vẫn được kiểm, và việc "Sale được xác
 * nhận" là một dòng dữ liệu có thể rút lại trong một câu SQL nếu chính sách đổi. Nếu thay vào
 * đó tôi nới điều kiện trong code, thì lần đổi ý sau sẽ là một lần sửa code và một lần deploy.
 *
 * <p><strong>Đánh đổi đã biết:</strong> người bán và người xác nhận tiền nay có thể là một —
 * đúng thứ mà báo cáo review xếp mức P1. Bù lại bằng dấu vết: mọi phiếu ghi
 * {@code received_by} và {@code confirmed_by}, và audit log ghi ai bấm nút. Cần tách nhiệm trở
 * lại thì thu hồi grant, không phải sửa code.
 *
 * <h2>Thu đủ mới đóng hợp đồng</h2>
 *
 * Xác nhận một phần thì tiền được ghi nhận và lead chuyển Won (mốc Won là khoản thu xác minh
 * dương ĐẦU TIÊN), nhưng hợp đồng ở lại {@code awaiting_payment} và gói chưa được cấp. Cấp gói
 * khi mới thu một phần là trao quyền lợi trước khi có tiền.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ContractPaymentConfirmationService {

    /** Quyền xác nhận tiền đã về. Sale/PT được cấp mã này theo quyết định của chủ dự án. */
    private static final String PERM_CONFIRM = "PAYMENT_CONFIRM";

    private final ContractRepository contractRepository;
    private final OrderItemRepository orderItemRepository;
    private final PaymentRepository paymentRepository;
    private final vn.vfl.crm.repository.MembershipRepository membershipRepository;
    private final MembershipGrantService grantService;
    private final vn.vfl.crm.service.membership.MembershipActivationService activationService;
    private final LeadService leadService;
    private final PermissionEvaluator permissionEvaluator;
    private final AuditService auditService;

    /** Kết quả cho màn hợp đồng vẽ lại ngay, không phải gọi thêm lượt nào. */
    public record KetQua(
            Long contractId,
            String workflowStatus,
            BigDecimal tongHopDong,
            BigDecimal daThu,
            BigDecimal conPhaiThu,
            /** Gói đã cấp; rỗng khi mới thu một phần. */
            List<Long> membershipIds,
            Long memberId,
            boolean daHoanTat,
            boolean idempotentReplay,
            /**
             * Vì sao gói chưa kích hoạt được — rỗng khi mọi gói đã sống.
             *
             * <p>Có phần tử nghĩa là tiền đã thu đủ và gói đã cấp, nhưng P02 chưa cho kích
             * hoạt. Hợp đồng khi đó dừng ở {@code signed}, KHÔNG phải {@code completed}: màn
             * không được báo "Đang hiệu lực" cho một hợp đồng mà gói của nó chưa sống.
             */
            List<String> vuongMacKichHoat) {
    }

    /**
     * Xác nhận đã thu tiền cho hợp đồng, và hoàn tất nếu đã thu đủ.
     *
     * @param contractId     hợp đồng
     * @param idempotencyKey khoá do client sinh, ổn định qua retry
     * @throws StateConflictException hợp đồng đã hoàn tất / đã huỷ, hoặc không có gì để xác nhận
     */
    @Transactional
    public KetQua xacNhanDaThanhToan(Long contractId, String idempotencyKey) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        Long tenantId = principal.getActiveTenantId();

        Contract contract = contractRepository.findById(contractId)
                .filter(c -> c.getTenant().getId().equals(tenantId))
                .orElseThrow(() -> new ResourceNotFoundException("Contract", contractId));

        Order order = contract.getOrder();
        if (order == null || order.getBranch() == null) {
            throw new StateConflictException("ORDER_INCOMPLETE",
                    "Hợp đồng " + contract.getContractNo() + " chưa gắn đơn hàng hoặc CLB bán.");
        }
        Long branchId = order.getBranch().getId();

        // Quyền TẠI CLB bán. Có quyền ở CLB A không xác nhận được tiền của CLB B.
        permissionEvaluator.requirePermission(principal, PERM_CONFIRM, branchId);

        /* Đã hoàn tất rồi thì trả lại kết quả cũ thay vì cấp gói lần hai. Đây là đường retry
           hay gặp nhất: mạng chập chờn sau khi server đã commit, người dùng bấm lại. */
        if (ContractWorkflow.COMPLETED.equals(contract.getWorkflowStatus())) {
            return ketQua(contract, order, true, true);
        }
        if (ContractWorkflow.VOID.equals(contract.getWorkflowStatus())) {
            throw new StateConflictException("INVALID_TRANSITION",
                    "Hợp đồng đã huỷ, không xác nhận thanh toán được.");
        }

        // ── 1. Xác nhận mọi phiếu thu đang chờ của đơn ───────────────────────────
        OffsetDateTime luc = OffsetDateTime.now();
        User actor = new User();
        actor.setId(principal.getUserId());

        List<Payment> choXacMinh = paymentRepository.findByOrderId(order.getId()).stream()
                .filter(p -> "pending".equals(p.getStatus()) && "receipt".equals(p.getDirection()))
                .toList();

        if (choXacMinh.isEmpty() && tongDaThu(order.getId()).signum() == 0) {
            /* Không có phiếu nào để xác nhận và cũng chưa thu đồng nào. Bấm "đã thanh toán" ở
               đây sẽ tạo ra tiền không tồn tại trong sổ. Phải ghi phiếu thu trước. */
            throw new FieldValidationException("payments",
                    "Chưa có phiếu thu nào cho hợp đồng này. Ghi phiếu thu trước khi xác nhận.");
        }

        for (Payment p : choXacMinh) {
            p.setStatus("confirmed");
            p.setConfirmedAt(luc);
            p.setConfirmedBy(actor);
            paymentRepository.save(p);
        }

        // ── 2. Mốc Won: khoản thu xác minh dương đầu tiên ────────────────────────
        if (order.getLead() != null && !"won".equals(order.getLead().getStage())) {
            choXacMinh.stream()
                    .filter(p -> p.getAmount() != null && p.getAmount().signum() > 0)
                    .findFirst()
                    .ifPresent(p -> leadService.markWon(order.getLead(), order.getId(), p.getId()));
        }

        // ── 3. Thu đủ chưa? ──────────────────────────────────────────────────────
        BigDecimal tong = tongHopDong(order.getId());
        BigDecimal daThu = tongDaThu(order.getId());

        if (daThu.compareTo(tong) < 0) {
            /* Thu một phần: tiền đã vào sổ, lead đã Won, nhưng gói CHƯA cấp. Cấp quyền lợi khi
               mới thu một phần là trao hàng trước khi có tiền. */
            contract.setWorkflowStatus(ContractWorkflow.AWAITING_PAYMENT);
            contract.setStatus(ContractWorkflow.documentStatusFor(ContractWorkflow.AWAITING_PAYMENT));
            contract.setUpdatedBy(principal.getUserId());
            contractRepository.save(contract);

            auditService.log("Contract", contract.getId(), "CONFIRM_PAYMENT_PARTIAL",
                    null, "daThu=" + daThu.toPlainString() + "/" + tong.toPlainString());
            return ketQua(contract, order, false, false);
        }

        // ── 4. Thu đủ → cấp gói, đóng hợp đồng. Tất cả trong transaction này. ────
        if (!"confirmed".equals(order.getStatus())) {
            // Cấp gói chỉ từ đơn đã xác nhận (MembershipGrantService kiểm lại điều này).
            order.setStatus("confirmed");
            if (order.getSoldAt() == null) {
                order.setSoldAt(luc);
            }
        }

        /* ── 4a. Ghi bằng chứng ký TRƯỚC khi cấp gói ─────────────────────────────

           Thứ tự này không tuỳ tiện. Điều kiện kích hoạt CONTRACT_SIGNED (P02
           `contractRequired`) đọc chính hợp đồng này; nếu ghi chữ ký sau bước kích hoạt thì
           kích hoạt luôn thấy một hợp đồng chưa ký và luôn từ chối.

           ck_contracts_signed_evidence đòi đã ký thì có signed_at + signature_mode +
           content_hash. Luồng một nút này coi việc xác nhận thanh toán là bằng chứng chốt:
           ghi rõ mode 'paper' và thời điểm, không bịa ra một chữ ký điện tử nào. */
        if (contract.getSignedAt() == null) {
            contract.setSignedAt(luc);
        }
        if (contract.getSignatureMode() == null) {
            contract.setSignatureMode("paper");
        }
        if (contract.getContentHash() == null) {
            contract.setContentHash(bamNoiDung(contract, tong));
        }
        contract.setWorkflowStatus(ContractWorkflow.SIGNED);
        contract.setStatus(ContractWorkflow.documentStatusFor(ContractWorkflow.SIGNED));
        contract.setUpdatedBy(principal.getUserId());
        contractRepository.save(contract);
        contractRepository.flush();

        // ── 4b. Cấp gói ─────────────────────────────────────────────────────────
        List<Long> daCap = new java.util.ArrayList<>();
        for (OrderItem item : orderItemRepository.findByOrderId(order.getId())) {
            GrantRequest req = new GrantRequest();
            req.setOrderItemId(item.getId());
            /* Khoá chống lặp ổn định theo dòng đơn: bấm lại nút không cấp gói lần hai, và
               MembershipGrantService còn có khoá tự nhiên (tenant, order_item, instance). */
            req.setIdempotencyKey(khoaCapGoi(idempotencyKey, item.getId()));
            var ra = grantService.grant(req);
            /* Một dòng đơn có thể sinh NHIỀU gói (instanceCount > 1 khi bán nhiều suất), nên
               gom hết chứ không lấy một. */
            if (ra != null && ra.getMemberships() != null) {
                for (var m : ra.getMemberships()) {
                    // DTO trả id dạng chuỗi (quy ước wire của nhóm hội viên).
                    if (m.getId() != null) daCap.add(Long.valueOf(m.getId()));
                }
            }
        }

        /* ── 4c. Kích hoạt ngay ───────────────────────────────────────────────────

           Quyết định nghiệp vụ 24/09: "Done hợp đồng = kích hoạt gói luôn". Trước đây bước
           này không tồn tại — gói ra đời ở `pending` và chờ ai đó sang màn Hội viên bấm
           "Kích hoạt". Kết quả là hợp đồng báo "Đang hiệu lực" trong khi gói vẫn "Chờ kích
           hoạt": hai màn nói hai chuyện về cùng một sự việc.

           Không kiểm thêm quyền: thẩm quyền của lệnh này là PAYMENT_CONFIRM đã kiểm ở đầu
           phương thức. Xem MembershipActivationService.kichHoatSauThanhToan. */
        List<String> vuongMac = new java.util.ArrayList<>();
        for (Long mid : daCap) {
            membershipRepository.findById(mid).ifPresent(m -> {
                String lyDo = activationService.kichHoatSauThanhToan(principal, m);
                if (lyDo != null) vuongMac.add(m.getMembershipNo() + ": " + lyDo);
            });
        }

        if (!vuongMac.isEmpty()) {
            /* Có gói chưa kích hoạt được thì hợp đồng KHÔNG được mang trạng thái hoàn tất.
               "completed" phải đồng nghĩa với "gói đã sống" — chính chỗ lệch này là thứ gây
               hiểu nhầm. Hợp đồng dừng ở `signed`; frontend suy ra "Chờ kích hoạt" từ
               signed + có gói pending (xem TrangThaiHopDong).

               Tiền đã ghi nhận và gói đã cấp thì KHÔNG cuộn lại: tiền là có thật, và huỷ một
               khoản đã thu vì gói chưa kích hoạt được là sai hơn nhiều. */
            auditService.log("Contract", contract.getId(), "CONFIRM_PAYMENT_AWAITING_ACTIVATION",
                    null, String.join(" | ", vuongMac));
            return ketQua(contract, order, false, false, vuongMac);
        }

        contract.setWorkflowStatus(ContractWorkflow.COMPLETED);
        contract.setStatus(ContractWorkflow.documentStatusFor(ContractWorkflow.COMPLETED));
        contract.setCompletedAt(luc);
        contract.setCompletedBy(principal.getUserId());
        contract.setUpdatedBy(principal.getUserId());
        contractRepository.save(contract);

        auditService.log("Contract", contract.getId(), "CONFIRM_PAYMENT_COMPLETE",
                null, "orderId=" + order.getId());

        return ketQua(contract, order, true, false, List.of());
    }

    // ════════════════════════════════════════════════════════════════════
    // Trợ giúp
    // ════════════════════════════════════════════════════════════════════

    private KetQua ketQua(Contract contract, Order order, boolean hoanTat, boolean replay) {
        return ketQua(contract, order, hoanTat, replay, List.of());
    }

    private KetQua ketQua(Contract contract, Order order, boolean hoanTat, boolean replay,
                          List<String> vuongMac) {
        BigDecimal tong = tongHopDong(order.getId());
        BigDecimal daThu = tongDaThu(order.getId());
        /* Gói đã cấp thì trả về, kể cả khi hợp đồng chưa hoàn tất vì còn vướng kích hoạt —
           màn cần trỏ được người dùng tới đúng gói đang mắc. */
        List<Long> ids = (hoanTat || !vuongMac.isEmpty())
                ? membershipIdsCuaDon(order.getTenant().getId(), order.getId())
                : List.of();
        return new KetQua(
                contract.getId(),
                contract.getWorkflowStatus(),
                tong,
                daThu,
                tong.subtract(daThu).max(BigDecimal.ZERO),
                ids,
                order.getCustomer() == null ? null : order.getCustomer().getId(),
                hoanTat,
                replay,
                vuongMac);
    }

    /** Tổng phải thu của đơn = tổng gross các dòng (đã trừ giảm giá, đã gồm thuế). */
    private BigDecimal tongHopDong(Long orderId) {
        return orderItemRepository.findByOrderId(orderId).stream()
                .map(OrderItem::getGrossAmount)
                .filter(java.util.Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Đã thu = tổng phiếu thu đã xác minh, TRỪ hoàn tiền đã xác minh.
     *
     * <p>Phiếu {@code pending} không tính: chưa ai khẳng định tiền đã về.
     */
    private BigDecimal tongDaThu(Long orderId) {
        BigDecimal tong = BigDecimal.ZERO;
        for (Payment p : paymentRepository.findByOrderId(orderId)) {
            if (!"confirmed".equals(p.getStatus()) || p.getAmount() == null) {
                continue;
            }
            if ("receipt".equals(p.getDirection())) {
                tong = tong.add(p.getAmount());
            } else if ("refund".equals(p.getDirection())) {
                tong = tong.subtract(p.getAmount());
            }
        }
        return tong.setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Gói đã cấp từ các dòng của đơn.
     *
     * <p>Dùng ở đường replay: lệnh chạy lại không cấp gói lần nữa nên không có kết quả mới để
     * trả, nhưng màn hợp đồng vẫn cần biết những gói nào đã sinh ra từ hợp đồng này.
     */
    private List<Long> membershipIdsCuaDon(Long tenantId, Long orderId) {
        List<Long> ids = new ArrayList<>();
        for (OrderItem item : orderItemRepository.findByOrderId(orderId)) {
            membershipRepository
                    .findByTenantIdAndOrderItemIdOrderByInstanceNoAsc(tenantId, item.getId())
                    .forEach(m -> ids.add(m.getId()));
        }
        return ids;
    }

    /** Khoá cấp gói ổn định theo (lệnh, dòng đơn) — retry cùng nút không cấp lần hai. */
    private static String khoaCapGoi(String idempotencyKey, Long orderItemId) {
        String base = idempotencyKey == null || idempotencyKey.isBlank()
                ? "contract-confirm" : idempotencyKey.trim();
        String key = base + ":item:" + orderItemId;
        return key.length() > 150 ? key.substring(0, 150) : key;
    }

    /**
     * Băm nội dung đã chốt, để chữ ký gắn với đúng bản này (FN08).
     *
     * <p>Không phải chữ ký số — chỉ là dấu vân tay của số hợp đồng và tổng tiền tại thời điểm
     * đóng. Đủ để phát hiện một hợp đồng bị sửa sau khi đã chốt.
     */
    private static String bamNoiDung(Contract contract, BigDecimal tong) {
        String nguon = contract.getContractNo() + "|" + contract.getContractType()
                + "|" + tong.toPlainString();
        try {
            byte[] h = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(nguon.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(h);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 không khả dụng", e);
        }
    }
}
