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
import vn.vfl.crm.repository.OrderItemParticipantRepository;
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

    /**
     * Loại sản phẩm cấp thành gói — khớp {@code MembershipGrantService.GRANTABLE_PRODUCT_TYPES}
     * (private ở lớp của c_goi). Chép lại để lọc TRƯỚC khi gọi cấp gói: lời gọi ném lỗi trong bean
     * @Transactional khác làm rollback-only cả lệnh phát hành dù bên này có bắt.
     */
    private static final java.util.Set<String> LOAI_CAP_GOI =
            java.util.Set.of("membership", "pt_package", "class_pack", "day_pass", "pool_ticket");

    private final ContractRepository contractRepository;
    private final OrderItemRepository orderItemRepository;
    private final OrderItemParticipantRepository orderItemParticipantRepository;
    private final PaymentRepository paymentRepository;
    private final vn.vfl.crm.repository.MembershipRepository membershipRepository;
    private final MembershipGrantService grantService;
    private final vn.vfl.crm.service.membership.MembershipActivationService activationService;
    private final LeadService leadService;
    private final PermissionEvaluator permissionEvaluator;
    private final AuditService auditService;
    /** ĐIỂM MÓC ĐỢT C — sự kiện "khoản thu đã xác nhận" (biên nhận PAY-08). Trường, không qua constructor. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private vn.vfl.crm.service.tien.SuKienTien suKienTien;
    /** 03/11 — ngưỡng phát hành theo % thu tối thiểu của gói. Trường, không qua constructor: unit test tự dựng
        service (null = thu đủ như trước). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private TraGopHopDong traGop;

    /** In bản phát hành khi thu đủ (TC-18). Trường, không qua constructor: unit test tự dựng service. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private vn.vfl.crm.service.sales.contract.pdf.HopDongPdfService pdfService;

    /**
     * Chuyện gì đã xảy ra — một giá trị, để FE rẽ nhánh theo nó thay vì suy từ ba cờ.
     *
     * <h2>Vì sao thêm, khi đã có daHoanTat / idempotentReplay / vuongMacKichHoat</h2>
     *
     * Ba trường ấy mô tả ĐÚNG, nhưng FE phải tự ghép chúng lại mới biết phải vẽ gì:
     * {@code !daHoanTat && vuongMac rỗng} là thu một phần, {@code !daHoanTat && vuongMac có
     * phần tử} là đã thu đủ nhưng gói chưa sống. Hai tình huống khác hẳn nhau mà trông giống
     * nhau ở cờ đầu tiên, nên bất cứ ai chỉ đọc {@code daHoanTat} sẽ vẽ sai một trong hai.
     *
     * <p>Ba trường cũ được GIỮ NGUYÊN, không thay thế: chúng đang được FE đọc, và đổi hợp đồng
     * dây cùng lúc với việc thêm ý nghĩa mới là cách chắc chắn để không biết cái nào hỏng.
     */
    public enum KetCuc {
        /** Tiền đã vào sổ nhưng chưa đủ; gói chưa cấp, hợp đồng ở {@code awaiting_payment}. */
        PARTIAL,
        /** Đã thu đủ, gói đã cấp và đang sống ngay; hợp đồng {@code completed} ("Đã kích hoạt"). */
        ACTIVATED,
        /**
         * Đã thu đủ, gói đã kích hoạt nhưng hiệu lực bắt đầu ở TƯƠNG LAI.
         *
         * <p>Khác {@link #ACTIVATED} ở chỗ khách chưa vào cửa được hôm nay, nên màn không được
         * nói "Đang hiệu lực" trống không. Phát sinh khi P02 đặt
         * {@code startDateRule = REQUESTED_DATE} và có ngày bắt đầu sau. Từ V35 hợp đồng LƯU
         * {@code awaiting_activation} ("Chờ kích hoạt") cho tới khi gói tới ngày (QĐ10).
         */
        SCHEDULED,
        /**
         * Đã thu đủ và đã cấp gói, nhưng có gói chưa kích hoạt được.
         *
         * <p>Hợp đồng LƯU {@code awaiting_activation} (V35; trước đó dừng ở {@code signed}). Lý do
         * nằm ở {@code vuongMacKichHoat}.
         */
        AWAITING_ACTIVATION,
        /** Lệnh đã chạy trước đó; đây là kết quả cũ đọc lại, không có gì mới được ghi. */
        REPLAY,
        /**
         * Đã thu đủ, hợp đồng Đã phát hành và gói đã cấp (chờ), nhưng KHÁCH CHƯA KÝ (TC-18).
         * Bước tiếp theo là Ký — ký trên màn hoặc đánh dấu ký giấy; ký xong gói mới kích hoạt.
         */
        AWAITING_SIGNATURE
    }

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
            List<String> vuongMacKichHoat,

            /** Một giá trị thay cho việc ghép ba cờ trên — xem {@link KetCuc}. */
            KetCuc outcome) {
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
        return xacNhanDaThanhToan(contractId, idempotencyKey, null);
    }

    /**
     * @param expectedVersion {@code updated_at} mà client đã nhìn thấy; {@code null} = bỏ kiểm
     *                        (first-writer-wins), khớp quy ước của các lệnh khác
     * @throws vn.vfl.crm.exception.StaleVersionException hợp đồng đã đổi từ lần client đọc
     */
    @Transactional
    public KetQua xacNhanDaThanhToan(Long contractId, String idempotencyKey,
                                     OffsetDateTime expectedVersion) {
        return xacNhan(contractId, idempotencyKey, expectedVersion, true);
    }

    /**
     * Contract import (sheet "DOANH SỐ", chủ repo 14/12): the money was collected before the sale was typed in,
     * so receipts written by the import are confirmed without the PAYMENT_CONFIRM grant. Same steps otherwise.
     */
    @Transactional
    public KetQua xacNhanTuLenhNhap(Long contractId, String idempotencyKey) {
        return xacNhan(contractId, idempotencyKey, null, false, true);
    }

    private KetQua xacNhan(Long contractId, String idempotencyKey, OffsetDateTime expectedVersion,
                           boolean kiemQuyen) {
        return xacNhan(contractId, idempotencyKey, expectedVersion, kiemQuyen, false);
    }

    /**
     * @param tuLenhNhap 18/12/2026: a contract imported from the sales sheet was already sold and handed over
     *                   at the club, so its packages are granted and activated even when the sheet shows only a
     *                   deposit (below the activation threshold). What is left stays as the contract's balance.
     */
    private KetQua xacNhan(Long contractId, String idempotencyKey, OffsetDateTime expectedVersion,
                           boolean kiemQuyen, boolean tuLenhNhap) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        Long tenantId = principal.getActiveTenantId();

        /* Khoá ghi ngay từ lượt đọc đầu, TRƯỚC mọi phép kiểm.

           Toàn bộ tính chống lặp của lệnh này nằm ở phép đọc `workflow_status` vài dòng dưới:
           đã `completed` thì trả kết quả cũ. Phép đọc ấy chỉ đúng nếu hai lời gọi không chạy
           song song — mà hai lần bấm cách nhau vài trăm mili giây thì chúng chạy song song.
           Xem ContractRepository.khoaDeGhi. */
        Contract contract = contractRepository.khoaDeGhi(tenantId, contractId)
                .orElseThrow(() -> new ResourceNotFoundException("Contract", contractId));

        /* Kiểm phiên bản SAU khi đã khoá, không phải trước: kiểm trước khoá thì giữa hai bước
           vẫn còn khe cho một lệnh khác chen vào, và client nhận 200 cho một hợp đồng đã đổi. */
        vn.vfl.crm.util.VersionCheck.assertNotStale(contract.getUpdatedAt(), expectedVersion);

        Order order = contract.getOrder();
        if (order == null || order.getBranch() == null) {
            throw new StateConflictException("ORDER_INCOMPLETE",
                    "Hợp đồng " + contract.getContractNo() + " chưa gắn đơn hàng hoặc CLB bán.");
        }
        Long branchId = order.getBranch().getId();

        // Quyền TẠI CLB bán. Có quyền ở CLB A không xác nhận được tiền của CLB B.
        if (kiemQuyen) permissionEvaluator.requirePermission(principal, PERM_CONFIRM, branchId);

        /* Đã hoàn tất rồi thì trả lại kết quả cũ thay vì cấp gói lần hai. Đây là đường retry
           hay gặp nhất: mạng chập chờn sau khi server đã commit, người dùng bấm lại. */
        /* 03/11 — đặt cọc / trả góp: hợp đồng đã kích hoạt vẫn nhận phiếu thu cho các kỳ còn lại. Không còn phiếu
           chờ thì đây đúng là lượt bấm lại — trả kết quả cũ; còn phiếu chờ thì xác nhận chúng (bước 1) rồi trả. */
        boolean daHoanTatTruoc = ContractWorkflow.COMPLETED.equals(contract.getWorkflowStatus());
        if (daHoanTatTruoc && paymentRepository.findByOrderId(order.getId()).stream()
                .noneMatch(p -> "pending".equals(p.getStatus()) && "receipt".equals(p.getDirection()))) {
            return ketQua(contract, order, true, true);
        }
        if (ContractWorkflow.VOID.equals(contract.getWorkflowStatus())) {
            throw new StateConflictException("INVALID_TRANSITION",
                    "Hợp đồng đã huỷ, không xác nhận thanh toán được.");
        }
        if (ContractWorkflow.TERMINATED.equals(contract.getWorkflowStatus())) {
            throw new StateConflictException("INVALID_TRANSITION",
                    "Hợp đồng đã chấm dứt (mọi gói đã huỷ), không xác nhận thanh toán được.");
        }
        /* `awaiting_activation` KHÔNG phải replay: bấm lại ở đây là "thử kích hoạt lại" — cấp gói
           và kích hoạt đều idempotent, nên lượt này chỉ còn việc kích hoạt gói còn vướng và đóng
           hợp đồng nếu mọi gói đã sống. */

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
            // ĐIỂM MÓC ĐỢT C — PAY-07/PAY-08: mỗi khoản thu vừa xác nhận → biên nhận (c_tien nghe).
            vn.vfl.crm.service.tien.SuKienTien.phat(suKienTien,
                    new vn.vfl.crm.service.tien.KhoanThuDaXacNhan(tenantId, p.getId(), order.getId()));
        }

        // ── 2. Mốc Won: khoản thu xác minh dương đầu tiên ────────────────────────
        if (order.getLead() != null && !"won".equals(order.getLead().getStage())) {
            choXacMinh.stream()
                    .filter(p -> p.getAmount() != null && p.getAmount().signum() > 0)
                    .findFirst()
                    .ifPresent(p -> leadService.markWon(order.getLead(), order.getId(), p.getId()));
        }

        if (daHoanTatTruoc) {
            contract.setUpdatedBy(principal.getUserId());
            contractRepository.save(contract);
            auditService.log("Contract", contract.getId(), "CONFIRM_PAYMENT_INSTALLMENT", null,
                    "daThu=" + tongDaThu(order.getId()).toPlainString());
            return ketQua(contract, order, true, false);
        }

        // ── 3. Thu đủ ngưỡng chưa? ───────────────────────────────────────────────
        /* 03/11 — đặt cọc / trả góp: ngưỡng = Σ dòng × "% thu tối thiểu" của gói (mặc định 100% = thu đủ). */
        BigDecimal tong = tongHopDong(order.getId());
        BigDecimal daThu = tongDaThu(order.getId());
        BigDecimal nguong = traGop == null ? tong : traGop.nguongPhatHanh(tenantId, order.getId()).min(tong);

        if (!tuLenhNhap && daThu.compareTo(nguong) < 0) {
            /* Thu một phần: tiền đã vào sổ, lead đã Won, nhưng gói CHƯA cấp. Cấp quyền lợi khi
               mới thu một phần là trao hàng trước khi có tiền.

               Chỉ kéo về `awaiting_payment` khi hợp đồng CHƯA qua bước đó. Hợp đồng đã phát
               hành / đã ký mà "đã thu" tụt dưới tổng (có phiếu hoàn) thì giữ nguyên tiến trình:
               lùi một chứng từ đã ký về "Chờ thu tiền" là xoá dấu vết của bước ký. */
            String wf = contract.getWorkflowStatus();
            if (wf == null || ContractWorkflow.DRAFT.equals(wf)
                    || ContractWorkflow.AWAITING_PAYMENT.equals(wf)) {
                contract.setWorkflowStatus(ContractWorkflow.AWAITING_PAYMENT);
                contract.setStatus(ContractWorkflow.documentStatusFor(ContractWorkflow.AWAITING_PAYMENT));
            }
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

        /* ── 4a. Chưa ký → chỉ PHÁT HÀNH, dừng ở bước Ký (TC-18-02/03/06/08) ─────────

           Trước 24/10 nút này tự đánh dấu "ký giấy" rồi kích hoạt gói luôn (quyết định 24/09, luồng
           một nút) — khách không bao giờ tới được bước ký tay trên màn, và PDF không có chữ ký của
           khách. Nay: thu đủ thì in bản phát hành và cấp gói ở trạng thái chờ; khách ký (trên màn
           hoặc ký giấy) ở lệnh SIGN của HopDongCommandService, và chính lệnh đó kích hoạt gói
           (chotSauKy). Hợp đồng đã ký từ trước (ký trước khi thu đủ) thì đi tiếp như cũ. */
        if (contract.getSignedAt() == null) {
            return phatHanhChoKy(contract, order, principal, luc, idempotencyKey);
        }
        if (contract.getContentHash() == null) {
            contract.setContentHash(bamNoiDung(contract, tong));
        }
        if (!ContractWorkflow.AWAITING_ACTIVATION.equals(contract.getWorkflowStatus())) {
            contract.setWorkflowStatus(ContractWorkflow.SIGNED);
            contract.setStatus(ContractWorkflow.documentStatusFor(ContractWorkflow.SIGNED));
        }
        contract.setUpdatedBy(principal.getUserId());
        contractRepository.save(contract);
        contractRepository.flush();

        // ── 4b. Cấp gói (idempotent — gói cấp lúc phát hành thì lượt này chỉ đọc lại) ──
        List<Long> daCap = capGoi(tenantId, order, idempotencyKey);
        if (tuLenhNhap && daThu.compareTo(nguong) < 0 && !daCap.isEmpty()) {
            /* The activation check (P02 payment ratio) reads the threshold the package was sold with: an
               imported package carries none, so it activates with the balance still to collect. */
            for (var m : membershipRepository.findAllById(daCap)) {
                m.setActivationPaymentRatioSnapshot(BigDecimal.ZERO);
                m.setActivationMinAmountSnapshot(null);
                membershipRepository.save(m);
            }
            membershipRepository.flush();
            auditService.log("Contract", contract.getId(), "IMPORT_ACTIVATE_UNPAID", null,
                    "daThu=" + daThu.toPlainString() + "/" + tong.toPlainString());
        }

        /* ── 4c. Kích hoạt ngay ───────────────────────────────────────────────────

           Quyết định nghiệp vụ 24/09: "Done hợp đồng = kích hoạt gói luôn". Trước đây bước
           này không tồn tại — gói ra đời ở `pending` và chờ ai đó sang màn Hội viên bấm
           "Kích hoạt". Kết quả là hợp đồng báo "Đang hiệu lực" trong khi gói vẫn "Chờ kích
           hoạt": hai màn nói hai chuyện về cùng một sự việc.

           Không kiểm thêm quyền: thẩm quyền của lệnh này là PAYMENT_CONFIRM đã kiểm ở đầu
           phương thức. Xem MembershipActivationService.kichHoatSauThanhToan. */
        List<String> vuongMac = kichHoatCacGoi(principal, daCap);

        /* ── 4d. Chốt trạng thái hợp đồng theo gói (QĐ10, 6.12) ──────────────────

           Còn gói chưa sống — vướng điều kiện (`pending`) hoặc hẹn ngày (`scheduled`) — thì
           hợp đồng LƯU `awaiting_activation` ("Chờ kích hoạt"), KHÔNG `completed`. Trước V35 gói
           hẹn ngày cho ra `completed` + completed_at: màn báo "Đang hiệu lực" cho một khách chưa
           vào cửa được. Gói tới ngày thì HopDongKichHoatListener đóng hợp đồng.

           Tiền đã ghi nhận và gói đã cấp thì KHÔNG cuộn lại: tiền là có thật, và huỷ một
           khoản đã thu vì gói chưa kích hoạt được là sai hơn nhiều. */
        String sau = chotTheoGoi(contract, principal.getUserId(), luc, vuongMac,
                goiCuaDon(tenantId, order.getId()), false);

        if (!vuongMac.isEmpty()) {
            auditService.log("Contract", contract.getId(), "CONFIRM_PAYMENT_AWAITING_ACTIVATION",
                    null, String.join(" | ", vuongMac));
            return ketQua(contract, order, false, false, vuongMac);
        }
        if (ContractWorkflow.AWAITING_ACTIVATION.equals(sau)) {
            /* Tiền đủ, gói đã chốt nhưng hẹn ngày: `daHoanTat` giữ nghĩa cũ ("không còn việc
               gì cho người bấm") để FE rẽ theo `outcome = SCHEDULED`, còn `workflowStatus` nói
               đúng sự thật: hợp đồng đang Chờ kích hoạt. */
            auditService.log("Contract", contract.getId(), "CONFIRM_PAYMENT_AWAITING_ACTIVATION",
                    null, "orderId=" + order.getId() + " (gói hẹn ngày)");
            return ketQua(contract, order, true, false, List.of());
        }

        auditService.log("Contract", contract.getId(), "CONFIRM_PAYMENT_COMPLETE",
                null, "orderId=" + order.getId());

        return ketQua(contract, order, true, false, List.of());
    }

    // ════════════════════════════════════════════════════════════════════
    // Phát hành và ký — luồng 4 bước (ORD-02, MEM-01, 6.12)
    // ════════════════════════════════════════════════════════════════════

    /**
     * Thu đủ mà khách chưa ký: phát hành hợp đồng (in bản phát hành, ghi content hash) và cấp gói ở
     * trạng thái chờ. KHÔNG ký thay khách, KHÔNG kích hoạt — MEM-02 đòi hợp đồng Đã ký.
     * Idempotent: bấm lại khi đã phát hành chỉ đọc lại kết quả.
     */
    private KetQua phatHanhChoKy(Contract contract, Order order, TenantUserPrincipal principal,
                                 OffsetDateTime luc, String idempotencyKey) {
        boolean moiPhatHanh = contract.getIssuedAt() == null;
        if (moiPhatHanh) {
            contract.setIssuedAt(luc);
            if (pdfService != null) pdfService.phatHanh(contract, principal.getUserId());
        }
        if (contract.getContentHash() == null) {
            contract.setContentHash(bamNoiDung(contract, tongHopDong(order.getId())));
        }
        contract.setWorkflowStatus(ContractWorkflow.ISSUED);
        contract.setStatus(ContractWorkflow.documentStatusFor(ContractWorkflow.ISSUED));
        contract.setUpdatedBy(principal.getUserId());
        contractRepository.save(contract);
        contractRepository.flush();

        capGoiKhiPhatHanh(contract, idempotencyKey);
        if (moiPhatHanh) {
            auditService.log("Contract", contract.getId(), "CONFIRM_PAYMENT_ISSUED", null,
                    "orderId=" + order.getId() + " (chờ khách ký)");
        }
        KetQua k = ketQua(contract, order, false, false);
        return new KetQua(k.contractId(), k.workflowStatus(), k.tongHopDong(), k.daThu(), k.conPhaiThu(),
                membershipIdsCuaDon(order.getTenant().getId(), order.getId()), k.memberId(), false,
                !moiPhatHanh, List.of(), KetCuc.AWAITING_SIGNATURE);
    }

    /**
     * Cấp gói khi hợp đồng chuyển "Đã phát hành" (AC-023, MEM-01 sau QĐ10).
     *
     * <p>KHÔNG kiểm quyền: thẩm quyền là của lệnh ISSUE ({@code PAYMENT_CONFIRM} tại CLB bán, đã
     * kiểm ở HopDongCommandService), và lệnh đó cũng đã kiểm thu đủ. KHÔNG kích hoạt: MEM-02
     * đòi hợp đồng Đã ký — kích hoạt chạy ở {@link #chotSauKy}.
     *
     * <p>Idempotent (AC-024): khoá tự nhiên (tenant, order_item, instance) của
     * MembershipGrantService trả lại gói đã có, nên phát hành lại / bấm xác nhận sau đó không
     * sinh gói thứ hai.
     *
     * @return id các gói của đơn (mới cấp hoặc đã có)
     */
    @Transactional
    public List<Long> capGoiKhiPhatHanh(Contract contract, String idempotencyKey) {
        Order order = contract.getOrder();
        Long tenantId = contract.getTenant().getId();
        if (!"confirmed".equals(order.getStatus())) {
            // Cấp gói chỉ từ đơn đã xác nhận (MembershipGrantService kiểm lại).
            order.setStatus("confirmed");
            if (order.getSoldAt() == null) order.setSoldAt(OffsetDateTime.now());
        }
        String khoa = idempotencyKey == null || idempotencyKey.isBlank()
                ? "phat-hanh:" + contract.getId() : idempotencyKey;
        List<Long> ids = capGoi(tenantId, order, khoa);
        auditService.log("Contract", contract.getId(), "GRANT_ON_ISSUE", null,
                "memberships=" + ids);
        return ids;
    }

    /**
     * Sau lệnh Ký: kích hoạt các gói đã cấp và chốt trạng thái hợp đồng (6.12).
     *
     * <ul>
     *   <li>Chưa cấp gói nào (hợp đồng phát hành trước đợt C) → giữ {@code signed}; COMPLETE vẫn
     *       chạy được để cấp + kích hoạt.</li>
     *   <li>Còn gói {@code pending|scheduled} → {@code awaiting_activation}.</li>
     *   <li>Mọi gói đã sống → {@code completed} + completed_at/by NGAY trong lệnh ký
     *       ("ngày bắt đầu là hôm nay thì chuyển ngay sau khi ký").</li>
     * </ul>
     *
     * <p>Không kiểm quyền: thẩm quyền là của lệnh SIGN. Hợp đồng phải đã được lưu ở
     * {@code signed} và flush TRƯỚC khi gọi — điều kiện CONTRACT_SIGNED của P02 đọc chính dòng đó.
     *
     * @return workflow_status sau khi chốt
     */
    @Transactional
    public String chotSauKy(Contract contract, TenantUserPrincipal principal) {
        Long tenantId = contract.getTenant().getId();
        Long orderId = contract.getOrder().getId();
        List<vn.vfl.crm.entity.membership.Membership> goi = goiCuaDon(tenantId, orderId);
        if (goi.isEmpty()) {
            return contract.getWorkflowStatus();
        }
        List<String> vuongMac = kichHoatCacGoi(principal, goi.stream()
                .map(vn.vfl.crm.entity.membership.Membership::getId).toList());
        String sau = chotTheoGoi(contract, principal.getUserId(), OffsetDateTime.now(), vuongMac,
                goiCuaDon(tenantId, orderId), true);
        if (!vuongMac.isEmpty()) {
            auditService.log("Contract", contract.getId(), "SIGN_AWAITING_ACTIVATION", null,
                    String.join(" | ", vuongMac));
        }
        return sau;
    }

    /**
     * Quyết định trạng thái hợp đồng từ trạng thái các gói — MỘT chỗ cho cả nút xác nhận và
     * lệnh ký, để hai đường không trôi khỏi nhau như đã từng (F-06).
     *
     * @param giuNeuChuaCoGoi true (đường ký): không có gói nào thì giữ nguyên trạng thái; false
     *                        (nút xác nhận): đơn không sinh gói (chỉ phí dịch vụ…) thì đóng luôn
     */
    private String chotTheoGoi(Contract contract, Long actorUserId, OffsetDateTime luc,
                               List<String> vuongMac,
                               List<vn.vfl.crm.entity.membership.Membership> goi,
                               boolean giuNeuChuaCoGoi) {
        if (goi.isEmpty() && giuNeuChuaCoGoi) return contract.getWorkflowStatus();

        boolean conCho = !vuongMac.isEmpty() || goi.stream()
                .anyMatch(m -> "pending".equals(m.getStatus()) || "scheduled".equals(m.getStatus()));
        boolean coSong = goi.isEmpty() || goi.stream().anyMatch(m -> "active".equals(m.getStatus()));

        String sau;
        if (conCho) {
            sau = ContractWorkflow.AWAITING_ACTIVATION;
            contract.setCompletedAt(null);
            contract.setCompletedBy(null);
        } else if (coSong) {
            sau = ContractWorkflow.COMPLETED;
            if (contract.getCompletedAt() == null) {
                contract.setCompletedAt(luc);
                contract.setCompletedBy(actorUserId);
            }
        } else {
            /* Mọi gói đã huỷ / hết hạn mà chưa từng sống: không phải "Đã kích hoạt". Chấm dứt là
               việc của luồng huỷ gói (HopDongChamDutService), không phải của nút này. */
            return contract.getWorkflowStatus();
        }
        contract.setWorkflowStatus(sau);
        contract.setStatus(ContractWorkflow.documentStatusFor(sau));
        contract.setUpdatedBy(actorUserId);
        contractRepository.save(contract);
        return sau;
    }

    /** Cấp gói cho mọi dòng đơn cấp được; trả id các gói (mới hoặc đã có). */
    private List<Long> capGoi(Long tenantId, Order order, String idempotencyKey) {
        List<Long> daCap = new java.util.ArrayList<>();
        for (OrderItem item : orderItemRepository.findByOrderId(order.getId())) {
            /* Dòng không cấp thành gói (phí dịch vụ, hàng quầy…) thì bỏ qua thay vì để
               MembershipGrantService ném PRODUCT_NOT_GRANTABLE: ném trong một bean @Transactional
               khác đánh dấu rollback-only cả lệnh phát hành. Dòng THIẾU phiên bản sản phẩm vẫn đi
               tiếp để nhận đúng lỗi PRODUCT_VERSION_MISSING như cũ. */
            var pv = item.getProductVersion();
            if (pv != null && pv.getProduct() != null
                    && !LOAI_CAP_GOI.contains(pv.getProduct().getProductType())) {
                continue;
            }
            GrantRequest req = new GrantRequest();
            req.setOrderItemId(item.getId());
            var participants = orderItemParticipantRepository
                    .findByTenantIdAndOrderItemIdOrderBySeatNoAsc(tenantId, item.getId());
            if (!participants.isEmpty()) {
                req.setParticipants(participants.stream()
                        .map(p -> GrantRequest.Participant.builder()
                                .customerId(p.getCustomer().getId())
                                .isBearer(false)
                                .relationshipLabel(p.getRelationshipLabel())
                                .build())
                        .toList());
            }
            /* Khoá chống lặp ổn định theo dòng đơn: bấm lại nút không cấp gói lần hai, và
               MembershipGrantService còn có khoá tự nhiên (tenant, order_item, instance). */
            req.setIdempotencyKey(khoaCapGoi(idempotencyKey, item.getId()));
            var ra = grantService.grantAfterPayment(req);
            /* Một dòng đơn có thể sinh NHIỀU gói (instanceCount > 1 khi bán nhiều suất), nên
               gom hết chứ không lấy một. */
            if (ra != null && ra.getMemberships() != null) {
                for (var m : ra.getMemberships()) {
                    // DTO trả id dạng chuỗi (quy ước wire của nhóm hội viên).
                    if (m.getId() != null) daCap.add(Long.valueOf(m.getId()));
                }
            }
        }
        return daCap;
    }

    /** Kích hoạt từng gói (gói đã active/scheduled thì bỏ qua); trả danh sách vướng mắc. */
    private List<String> kichHoatCacGoi(TenantUserPrincipal principal, List<Long> membershipIds) {
        List<String> vuongMac = new java.util.ArrayList<>();
        for (Long mid : membershipIds) {
            membershipRepository.findById(mid).ifPresent(m -> {
                if (!"pending".equals(m.getStatus())) return;
                String lyDo = activationService.kichHoatSauThanhToan(principal, m);
                if (lyDo != null) vuongMac.add(m.getMembershipNo() + ": " + lyDo);
            });
        }
        return vuongMac;
    }

    /** Mọi gói sinh từ các dòng của đơn. */
    private List<vn.vfl.crm.entity.membership.Membership> goiCuaDon(Long tenantId, Long orderId) {
        List<vn.vfl.crm.entity.membership.Membership> ra = new ArrayList<>();
        for (OrderItem item : orderItemRepository.findByOrderId(orderId)) {
            ra.addAll(membershipRepository
                    .findByTenantIdAndOrderItemIdOrderByInstanceNoAsc(tenantId, item.getId()));
        }
        return ra;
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
                vuongMac,
                ketCuc(hoanTat, replay, vuongMac, ids));
    }

    /**
     * Rút một giá trị từ đúng những gì đã xảy ra.
     *
     * <p>Suy ở MỘT chỗ, từ cùng bộ dữ liệu mà ba cờ cũ dựng lên, nên không có đường nào để
     * {@code outcome} và ba cờ nói khác nhau.
     */
    private KetCuc ketCuc(boolean hoanTat, boolean replay, List<String> vuongMac,
                          List<Long> membershipIds) {
        /* REPLAY đứng trước mọi thứ: lệnh không ghi gì lần này, nên mọi câu khác đều là mô tả
           một việc đã xảy ra ở lượt trước chứ không phải ở lượt này. */
        if (replay) return KetCuc.REPLAY;
        if (!vuongMac.isEmpty()) return KetCuc.AWAITING_ACTIVATION;
        if (!hoanTat) return KetCuc.PARTIAL;

        /* Gói đã chốt nhưng hiệu lực bắt đầu ở tương lai thì khách chưa vào cửa được hôm nay.
           Đọc TRẠNG THÁI thật của gói chứ không suy từ chính sách: P02 nói cái gì ĐƯỢC PHÉP,
           còn gói thì nói cái gì ĐÃ XẢY RA, và chỉ cái sau mới là thứ màn cần vẽ.

           Từ V12, gói hẹn trước mang hẳn status `scheduled`, nên câu hỏi này trả lời được
           bằng một cột thay vì bằng phép so ngày — cùng lý do `scheduled` ra đời. */
        for (Long mid : membershipIds) {
            var m = membershipRepository.findById(mid).orElse(null);
            if (m != null && "scheduled".equals(m.getStatus())) {
                return KetCuc.SCHEDULED;
            }
        }
        return KetCuc.ACTIVATED;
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
