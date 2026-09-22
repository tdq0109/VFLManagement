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

        // Generate receipt number
        Integer maxSeq = paymentRepository.findMaxReceiptNoSequence(tenantId);
        int nextSeq = (maxSeq != null ? maxSeq : 0) + 1;
        String receiptNo = String.format("RCP-%05d", nextSeq);

        User receivedBy = new User();
        receivedBy.setId(TenantContext.getCurrentUserId());

        Payment payment = Payment.builder()
                .tenant(tenant).receiptNo(receiptNo).order(order)
                .direction("receipt").method(req.getMethod())
                .status("pending").amount(req.getAmount())
                .paidAt(req.getPaidAt() != null ? req.getPaidAt() : OffsetDateTime.now())
                .receivedBy(receivedBy)
                .externalReference(req.getExternalReference())
                .idempotencyKey(req.getIdempotencyKey())
                .notes(req.getNotes())
                .build();

        payment = paymentRepository.save(payment);
        auditService.log("Payment", payment.getId(), "RECORD", null, req);
        return toResponse(payment);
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
        return toResponse(payment);
    }

    @Transactional
    @PreAuthorize("hasAuthority('FINANCE_WRITE')")
    public PaymentResponse recordRefund(Long originalPaymentId, BigDecimal amount, String reason) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Payment original = paymentRepository.findByTenantIdAndId(tenantId, originalPaymentId)
                .orElseThrow(() -> new IllegalArgumentException("Original payment not found"));

        if (!"confirmed".equals(original.getStatus())) {
            throw new IllegalStateException("Can only refund confirmed payments");
        }
        if (amount.compareTo(original.getAmount()) > 0) {
            throw new IllegalArgumentException("Refund cannot exceed original payment amount");
        }

        Tenant tenant = new Tenant();
        tenant.setId(tenantId);
        User receivedBy = new User();
        receivedBy.setId(TenantContext.getCurrentUserId());

        Integer maxSeq = paymentRepository.findMaxReceiptNoSequence(tenantId);
        String receiptNo = String.format("RCP-%05d", (maxSeq != null ? maxSeq : 0) + 1);

        Payment refund = Payment.builder()
                .tenant(tenant).receiptNo(receiptNo).order(original.getOrder())
                .direction("refund").originalPayment(original)
                .method(original.getMethod())
                .status("confirmed").amount(amount)
                .paidAt(OffsetDateTime.now())
                .confirmedAt(OffsetDateTime.now())
                .receivedBy(receivedBy).confirmedBy(receivedBy)
                .idempotencyKey("REFUND-" + originalPaymentId + "-" + System.currentTimeMillis())
                .notes(reason)
                .build();

        refund = paymentRepository.save(refund);
        auditService.log("Payment", refund.getId(), "REFUND", null, reason);
        return toResponse(refund);
    }

    @Transactional(readOnly = true)
    public List<PaymentResponse> listByOrder(Long orderId) {
        return paymentRepository.findByOrderId(orderId).stream()
                .map(this::toResponse).toList();
    }

    private void triggerWonIfApplicable(Payment payment) {
        Order order = payment.getOrder();
        if (order.getLead() != null) {
            Lead lead = order.getLead();
            // Check if lead is not already won
            if (!"won".equals(lead.getStage())) {
                // Check if this is the first confirmed receipt > 0
                List<Payment> confirmed = paymentRepository.findByOrderId(order.getId()).stream()
                        .filter(p -> "confirmed".equals(p.getStatus()) && "receipt".equals(p.getDirection())
                                && p.getAmount().compareTo(BigDecimal.ZERO) > 0)
                        .toList();
                if (confirmed.size() == 1) { // only the current one
                    leadService.markWon(lead, order.getId(), payment.getId());
                }
            }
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
