package vn.vfl.crm.controller.finance;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vn.vfl.crm.dto.common.ApiResponse;
import vn.vfl.crm.dto.finance.*;
import vn.vfl.crm.service.finance.PaymentService;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService paymentService;

    @PostMapping("/payments")
    public ResponseEntity<ApiResponse<PaymentResponse>> record(@Valid @RequestBody CreatePaymentRequest req) {
        return ResponseEntity.ok(ApiResponse.ok(paymentService.recordPayment(req)));
    }

    @PostMapping("/payments/{id}/confirm")
    public ResponseEntity<ApiResponse<PaymentResponse>> confirm(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok(paymentService.confirmPayment(id)));
    }

    @PostMapping("/payments/{id}/refund")
    public ResponseEntity<ApiResponse<PaymentResponse>> refund(
            @PathVariable Long id, @RequestParam BigDecimal amount,
            @RequestParam(required = false) String reason) {
        return ResponseEntity.ok(ApiResponse.ok(paymentService.recordRefund(id, amount, reason)));
    }

    @GetMapping("/orders/{orderId}/payments")
    public ResponseEntity<ApiResponse<List<PaymentResponse>>> listByOrder(@PathVariable Long orderId) {
        return ResponseEntity.ok(ApiResponse.ok(paymentService.listByOrder(orderId)));
    }
}
