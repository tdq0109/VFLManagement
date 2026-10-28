package vn.vfl.crm.service.finance;

import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.finance.*;
import vn.vfl.crm.entity.customer.Lead;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.Payment;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.crm.LeadService;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Payment service (FIN02).
 * Records payments with idempotency key, confirms payments which triggers CRM07 won.
 */
@Service
@RequiredArgsConstructor
public class PaymentService {

    private final PaymentRepository paymentRepository;
    private final OrderRepository orderRepository;
    private final LeadService leadService;
    private final AuditService auditService;
    private final PhanBoThanhToan phanBoThanhToan;
    /** PAY-15: phiếu tiền mặt vào ca thu ngân đang mở của CLB (V28 cash_sessions). */
    private final vn.vfl.crm.service.pos.GanCaThuNgan ganCa;
    /** PAY-19: phiếu chỉ ghi đúng số còn phải thu; phần dư chuyển khoản / thẻ → yêu cầu hoàn trả thừa. */
    private final vn.vfl.crm.service.tien.ThuThuaService thuThua;
    /** PAY-12: số còn phải thu đọc từ v_cong_no_don (một công thức duy nhất). */
    private final vn.vfl.crm.service.tien.CongNoService congNo;
    /** ĐIỂM MÓC ĐỢT C — sự kiện "khoản thu đã xác nhận" (biên nhận PAY-08). Trường, không qua constructor. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private vn.vfl.crm.service.tien.SuKienTien suKienTien;
    private final vn.vfl.crm.service.sales.DonKhongHopDongService donKhongHopDong;
    private final org.springframework.context.ApplicationEventPublisher events;

    @Transactional
    /* Lập phiếu thu và XÁC MINH phiếu thu là hai quyền khác nhau (V7).

       Vai trò ADMIN không còn tự có quyền: `hasRole('ADMIN')` là bypass theo tên vai trò,
       đúng thứ mà mô hình grant của hệ thống này bỏ đi. Muốn ADMIN thu tiền thì cấp grant. */
    @PreAuthorize("hasAuthority('PAYMENT_COLLECT') or hasAuthority('FINANCE_WRITE')")
    public PaymentResponse recordPayment(CreatePaymentRequest req) {
        Long tenantId = TenantContext.getCurrentTenantId();

        // Idempotency check
        Optional<Payment> existing = paymentRepository.findByTenantIdAndIdempotencyKey(tenantId, req.getIdempotencyKey());
        if (existing.isPresent()) {
            return toResponse(existing.get());
        }

        Tenant tenant = new Tenant();
        tenant.setId(tenantId);
        Order order = orderRepository.findByTenantIdAndId(tenantId, req.getOrderId())
                .orElseThrow(() -> new IllegalArgumentException("Order not found"));

        if (!"confirmed".equals(order.getStatus())) {
            throw new IllegalStateException("Can only pay for confirmed orders");
        }

        /* PAY-19 (đợt C): không còn chặn cứng thu vượt — phiếu ghi min(số đưa, còn thu được), phần dư
           chuyển khoản / thẻ thành yêu cầu hoàn trả thừa sau khi phiếu đã lưu; tiền mặt dư là tiền thối. */
        var tach = thuThua.tach(order, req.getAmount(), congNo.conThuDuoc(tenantId, order.getId()),
                req.getMethod(), "amount");

        // Số phiếu RCP-nnnnn: khoá cấp số của tenant (như mọi đường lập phiếu khác) rồi lấy số kế tiếp của dãy.
        paymentRepository.lockReceiptNo(tenantId);
        Long maxSeq = paymentRepository.maxSoRcp(tenantId);
        long nextSeq = (maxSeq != null ? maxSeq : 0L) + 1;
        String receiptNo = String.format("RCP-%05d", nextSeq);

        User receivedBy = new User();
        receivedBy.setId(TenantContext.getCurrentUserId());

        Payment payment = Payment.builder()
                .tenant(tenant).receiptNo(receiptNo).order(order)
                .direction("receipt").method(req.getMethod())
                .status("pending").amount(tach.ghiNhan())
                .paidAt(req.getPaidAt() != null ? req.getPaidAt() : OffsetDateTime.now())
                .receivedBy(receivedBy)
                .externalReference(req.getExternalReference())
                .idempotencyKey(req.getIdempotencyKey())
                .notes(req.getNotes())
                .build();

        payment = paymentRepository.save(payment);
        ganCa.ganPhieuMoi(tenantId, order.getBranch().getId(), payment.getId(), payment.getMethod(), "receipt");
        /* Xem PhanBoThanhToan: phần kích hoạt gói đọc payment_allocations chứ không đọc
           payments, nên một phiếu không được chia sẽ không bao giờ đẩy gói qua ngưỡng. */
        phanBoThanhToan.phanBo(payment, order);
        if (tach.coDu()) thuThua.sauKhiGhiPhieu(payment, tach.phanDu(), payment.getMethod());
        auditService.log("Payment", payment.getId(), "RECORD", null, req);
        PaymentResponse ra = toResponse(payment);
        if (tach.coDu()) {
            if ("cash".equals(payment.getMethod())) ra.setTienThoi(tach.phanDu());
            else ra.setPhanDuChoHoan(tach.phanDu());
        }
        return ra;
    }

    @Transactional
    /* Xác minh = khẳng định tiền đã thực sự về. Người lập phiếu không mặc nhiên làm được
       việc này: PAYMENT_COLLECT không có ở đây. */
    @PreAuthorize("hasAuthority('PAYMENT_CONFIRM') or hasAuthority('FINANCE_WRITE')")
    public PaymentResponse confirmPayment(Long paymentId) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Payment payment = paymentRepository.findByTenantIdAndId(tenantId, paymentId)
                .orElseThrow(() -> new IllegalArgumentException("Payment not found"));

        if (!"pending".equals(payment.getStatus())) {
            throw new IllegalStateException("Only pending payments can be confirmed");
        }

        User confirmedBy = new User();
        confirmedBy.setId(TenantContext.getCurrentUserId());

        payment.setStatus("confirmed");
        payment.setConfirmedAt(OffsetDateTime.now());
        payment.setConfirmedBy(confirmedBy);
        payment = paymentRepository.save(payment);

        // CRM07: Won trigger — first confirmed receipt > 0 of order's lead
        if (payment.getAmount().compareTo(BigDecimal.ZERO) > 0) {
            triggerWonIfApplicable(payment);
        }

        auditService.log("Payment", payment.getId(), "CONFIRM", "pending", "confirmed");
        // ĐIỂM MÓC ĐỢT C — PAY-07/PAY-08: khoản thu xác nhận → biên nhận (c_tien nghe).
        if ("receipt".equals(payment.getDirection())) {
            vn.vfl.crm.service.tien.SuKienTien.phat(suKienTien, new vn.vfl.crm.service.tien.KhoanThuDaXacNhan(
                    tenantId, payment.getId(), payment.getOrder().getId()));
        }

        /* Đơn không qua hợp đồng (vé trải nghiệm có phí, đơn phí dịch vụ) thu đủ qua đường phiếu
           thu thường cũng phải báo như nút "Thu tiền" của nó (V36). */
        Order o = payment.getOrder();
        if ("pos".equals(o.getChannel())
                && donKhongHopDong.daThu(o.getId()).compareTo(donKhongHopDong.tongPhaiThu(o.getId())) >= 0) {
            events.publishEvent(new vn.vfl.crm.service.sales.DonKhongHopDongService.DonDaThuDu(tenantId, o.getId()));
        }
        return toResponse(payment);
    }

    /**
     * API hoàn tiền cũ — ĐÃ ĐÓNG ở đợt C.
     *
     * <p>Bản cũ ghi thẳng một phiếu hoàn {@code confirmed} chỉ với FINANCE_WRITE: không người duyệt, không
     * gắn huỷ gói, không vào ca. PAY-09 đòi Kế toán trưởng duyệt (và Ban điều hành khi vượt ngưỡng) và
     * không ai tự duyệt — một lối tắt như thế làm luật đó vô nghĩa. Màn hình chưa từng gọi endpoint này;
     * hoàn tiền nay đi qua {@code /api/v1/refund-requests} ({@code HoanTienService}).
     */
    @Transactional
    @PreAuthorize("hasAuthority('FINANCE_WRITE')")
    public PaymentResponse recordRefund(Long originalPaymentId, BigDecimal amount, String reason) {
        throw vn.vfl.crm.exception.ProblemException.gone(
                "Hoàn tiền phải qua yêu cầu hoàn có duyệt (POST /api/v1/refund-requests).", "REFUND_NEEDS_APPROVAL");
    }

    @Transactional(readOnly = true)
    public List<PaymentResponse> listByOrder(Long orderId) {
        return paymentRepository.findByOrderId(orderId).stream()
                .map(this::toResponse).toList();
    }

    /**
     * Mốc Won: khoản thu <strong>đã xác minh</strong>, dương, ĐẦU TIÊN của đơn.
     *
     * <h3>Điều kiện là "chưa won", không phải "đếm được đúng một phiếu"</h3>
     *
     * Bản trước đòi {@code confirmed.size() == 1}. Ý định đúng — "đây là phiếu đầu tiên" —
     * nhưng cách đo sai ở một trường hợp có thật: nếu lần xác minh đầu KHÔNG kích hoạt được
     * Won (đơn chưa gắn lead lúc đó, hoặc lead đang đóng), thì đến phiếu thứ hai
     * {@code size()} đã là 2 và điều kiện không bao giờ đúng nữa — lead ở lại trạng thái cũ
     * vĩnh viễn dù khách đã trả tiền.
     *
     * <p>{@code !"won".equals(stage)} một mình đã đủ idempotent: đã won thì không won lần
     * nữa, chưa won mà có tiền xác minh thì won. Việc xác nhận lại cùng một phiếu cũng không
     * tạo mốc thứ hai vì lần trước đã đổi stage.
     *
     * <h3>Hoàn tiền không xoá lịch sử won</h3>
     *
     * Phiếu hoàn mang {@code direction = 'refund'} nên không lọt vào điều kiện này, và không
     * có nhánh nào gỡ {@code won_at}. Một lần đã thắng là một sự kiện đã xảy ra; hoàn tiền là
     * sự kiện khác, ghi riêng.
     */
    private void triggerWonIfApplicable(Payment payment) {
        Order order = payment.getOrder();
        if (order.getLead() == null) {
            return;
        }
        Lead lead = order.getLead();
        if ("won".equals(lead.getStage())) {
            return;
        }
        boolean laKhoanThuDuongDaXacMinh =
                "confirmed".equals(payment.getStatus())
                        && "receipt".equals(payment.getDirection())
                        && payment.getAmount() != null
                        && payment.getAmount().compareTo(BigDecimal.ZERO) > 0;
        if (laKhoanThuDuongDaXacMinh) {
            leadService.markWon(lead, order.getId(), payment.getId());
        }
    }

    private PaymentResponse toResponse(Payment p) {
        return PaymentResponse.builder()
                .id(p.getId()).receiptNo(p.getReceiptNo())
                .orderId(p.getOrder().getId())
                .direction(p.getDirection()).method(p.getMethod())
                .status(p.getStatus()).amount(p.getAmount())
                .posFee(p.getPosFee())
                .paidAt(p.getPaidAt()).confirmedAt(p.getConfirmedAt())
                .externalReference(p.getExternalReference())
                .notes(p.getNotes()).createdAt(p.getCreatedAt())
                .build();
    }
}
