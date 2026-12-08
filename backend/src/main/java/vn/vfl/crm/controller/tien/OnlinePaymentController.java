package vn.vfl.crm.controller.tien;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import vn.vfl.crm.dto.sales.HopDongViews;
import vn.vfl.crm.service.tien.online.OnlinePaymentService;

/**
 * Staff endpoints for VNPAY / MoMo payment on a contract. Permission is checked in the service
 * ({@code PAYMENT_COLLECT} at the selling branch).
 */
@RestController
@RequestMapping("/api/v1/contracts/{id}/online-payments")
@RequiredArgsConstructor
public class OnlinePaymentController {

    public record CreateRequest(Long amount, String provider) {}

    private final OnlinePaymentService service;

    @PostMapping
    public OnlinePaymentService.Created create(@PathVariable Long id, @RequestBody CreateRequest body,
                                               HttpServletRequest req) {
        long amount = body == null || body.amount() == null ? 0 : body.amount();
        return service.create(id, amount, body == null ? null : body.provider(), clientIp(req));
    }

    @GetMapping("/{txnRef}")
    public OnlinePaymentService.Status status(@PathVariable Long id, @PathVariable String txnRef) {
        return service.status(id, txnRef);
    }

    @PostMapping("/{txnRef}/receipt")
    public HopDongViews.HopDong recordReceipt(@PathVariable Long id, @PathVariable String txnRef) {
        return service.recordReceipt(id, txnRef);
    }

    /** VNPAY needs an IPv4-looking address; behind the proxy the first X-Forwarded-For value is the client. */
    static String clientIp(HttpServletRequest req) {
        String xff = req.getHeader("X-Forwarded-For");
        String ip = xff != null && !xff.isBlank() ? xff.split(",")[0].trim() : req.getRemoteAddr();
        return ip == null || ip.contains(":") ? "127.0.0.1" : ip;
    }
}
