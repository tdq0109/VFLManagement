package vn.vfl.crm.controller.tichhop;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vn.vfl.crm.service.tien.online.MomoClient;
import vn.vfl.crm.service.tien.online.OnlinePaymentIpnService;
import vn.vfl.crm.service.tien.online.OnlinePaymentIpnService.Result;
import vn.vfl.crm.service.tien.online.VnpayClient;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Public callbacks from VNPAY and MoMo. No JWT: every request is authenticated by the gateway signature
 * (HMAC) and rejected when it does not match. The return pages only show a fixed message; the result that
 * counts is the IPN.
 */
@RestController
@RequestMapping("/api/v1/integrations")
@Slf4j
public class PaymentGatewayWebhookController {

    private final VnpayClient vnpay;
    private final MomoClient momo;
    private final OnlinePaymentIpnService ipn;
    private final ObjectMapper json;

    public PaymentGatewayWebhookController(VnpayClient vnpay, MomoClient momo, OnlinePaymentIpnService ipn,
                                           ObjectMapper json) {
        this.vnpay = vnpay;
        this.momo = momo;
        this.ipn = ipn;
        this.json = json;
    }

    @GetMapping("/vnpay/ipn")
    public Map<String, String> vnpayIpn(@RequestParam Map<String, String> p) {
        if (!vnpay.verify(p)) return rsp("97", "Invalid signature");
        long amount;
        try {
            long raw = Long.parseLong(p.getOrDefault("vnp_Amount", ""));
            if (raw % 100 != 0) return rsp("04", "Invalid amount");
            amount = raw / 100;
        } catch (NumberFormatException e) {
            return rsp("99", "Unknown error");
        }
        boolean ok = "00".equals(p.get("vnp_ResponseCode")) && "00".equals(p.get("vnp_TransactionStatus"));
        Result r = ipn.apply(p.get("vnp_TxnRef"), "vnpay", amount, ok, p.get("vnp_TransactionNo"),
                p.get("vnp_ResponseCode"));
        return switch (r) {
            case OK -> rsp("00", "Confirm Success");
            case NOT_FOUND -> rsp("01", "Order not found");
            case WRONG_AMOUNT -> rsp("04", "Invalid amount");
            case ALREADY_CONFIRMED -> rsp("02", "Order already confirmed");
        };
    }

    @GetMapping(value = "/vnpay/return", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> vnpayReturn(@RequestParam Map<String, String> p) {
        boolean ok = vnpay.verify(p) && "00".equals(p.get("vnp_ResponseCode"));
        return page(ok);
    }

    @PostMapping("/momo/ipn")
    public ResponseEntity<Void> momoIpn(@RequestBody byte[] body) {
        JsonNode n;
        try {
            n = json.readTree(body);
        } catch (Exception e) {
            return ResponseEntity.badRequest().build();
        }
        if (!momo.verifyIpn(n)) {
            log.warn("IPN MoMo: chữ ký sai");
            return ResponseEntity.badRequest().build();
        }
        Result r = ipn.apply(n.path("orderId").asText(null), "momo", n.path("amount").asLong(-1),
                n.path("resultCode").asInt(-1) == 0, n.path("transId").asText(null), n.path("resultCode").asText(null));
        if (r != Result.OK && r != Result.ALREADY_CONFIRMED) log.warn("IPN MoMo {}: {}", n.path("orderId").asText(), r);
        return ResponseEntity.status(HttpStatus.NO_CONTENT).build();
    }

    @GetMapping(value = "/momo/return", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> momoReturn(@RequestParam Map<String, String> p) {
        return page("0".equals(p.get("resultCode")));
    }

    private static Map<String, String> rsp(String code, String message) {
        return Map.of("RspCode", code, "Message", message);
    }

    /** Fixed text only: nothing from the request is echoed back. */
    private static ResponseEntity<String> page(boolean ok) {
        String msg = ok ? "Thanh toán thành công. Bạn có thể đóng trang này."
                : "Thanh toán chưa thành công. Vui lòng liên hệ nhân viên.";
        String html = "<!doctype html><html lang=\"vi\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>Thanh toán</title></head>"
                + "<body style=\"font-family:sans-serif;text-align:center;padding:48px 16px\"><h2>" + msg
                + "</h2><p>Kết quả chính thức do hệ thống xác nhận.</p></body></html>";
        return ResponseEntity.ok().contentType(new MediaType("text", "html", StandardCharsets.UTF_8)).body(html);
    }
}
