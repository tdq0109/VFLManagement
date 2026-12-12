package vn.vfl.crm.service.tien.online;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;

/**
 * VNPAY (vnpay_pay v2.1): builds the payment URL and verifies signed callbacks (IPN and return URL).
 *
 * <p>Signature = HMAC-SHA512 over the sorted {@code vnp_*} query string (values URL-encoded), keyed with the
 * merchant hash secret. Credentials come from configuration only; nothing is stored in the repo.
 */
@Component
public class VnpayClient {

    private static final DateTimeFormatter NGAY = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    private final String tmnCode;
    private final String hashSecret;
    private final String payUrl;

    public VnpayClient(@Value("${app.online-payment.vnpay.tmn-code:}") String tmnCode,
                       @Value("${app.online-payment.vnpay.hash-secret:}") String hashSecret,
                       @Value("${app.online-payment.vnpay.pay-url:https://sandbox.vnpayment.vn/paymentv2/vpcpay.html}")
                       String payUrl) {
        this.tmnCode = tmnCode == null ? "" : tmnCode.trim();
        this.hashSecret = hashSecret == null ? "" : hashSecret.trim();
        this.payUrl = payUrl;
    }

    public boolean isConfigured() {
        return !tmnCode.isEmpty() && !hashSecret.isEmpty();
    }

    /** Payment URL the customer opens (or scans as QR). {@code amountVnd} is whole dong. */
    public String createUrl(String txnRef, long amountVnd, String orderInfo, String ip, String returnUrl,
                            OffsetDateTime createdAt, OffsetDateTime expiresAt) {
        TreeMap<String, String> p = new TreeMap<>();
        p.put("vnp_Version", "2.1.0");
        p.put("vnp_Command", "pay");
        p.put("vnp_TmnCode", tmnCode);
        p.put("vnp_Amount", String.valueOf(amountVnd * 100));
        p.put("vnp_CurrCode", "VND");
        p.put("vnp_TxnRef", txnRef);
        p.put("vnp_OrderInfo", orderInfo);
        p.put("vnp_OrderType", "other");
        p.put("vnp_Locale", "vn");
        p.put("vnp_ReturnUrl", returnUrl);
        p.put("vnp_IpAddr", ip);
        p.put("vnp_CreateDate", createdAt.atZoneSameInstant(VN).format(NGAY));
        p.put("vnp_ExpireDate", expiresAt.atZoneSameInstant(VN).format(NGAY));
        String query = encode(p);
        return payUrl + "?" + query + "&vnp_SecureHash=" + sign(hashSecret, query);
    }

    /** True when {@code vnp_SecureHash} matches the other {@code vnp_*} parameters. */
    public boolean verify(Map<String, String> params) {
        String given = params.get("vnp_SecureHash");
        if (given == null || hashSecret.isEmpty()) return false;
        TreeMap<String, String> p = new TreeMap<>();
        params.forEach((k, v) -> {
            if (k.startsWith("vnp_") && !k.equals("vnp_SecureHash") && !k.equals("vnp_SecureHashType") && v != null) {
                p.put(k, v);
            }
        });
        String expected = sign(hashSecret, encode(p));
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),
                given.toLowerCase(java.util.Locale.ROOT).getBytes(StandardCharsets.US_ASCII));
    }

    static String encode(TreeMap<String, String> p) {
        StringBuilder sb = new StringBuilder();
        for (var e : p.entrySet()) {
            if (e.getValue() == null || e.getValue().isEmpty()) continue;
            if (sb.length() > 0) sb.append('&');
            sb.append(URLEncoder.encode(e.getKey(), StandardCharsets.US_ASCII)).append('=')
                    .append(URLEncoder.encode(e.getValue(), StandardCharsets.US_ASCII));
        }
        return sb.toString();
    }

    static String sign(String secret, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA512");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
            return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("Không ký được yêu cầu VNPAY", e);
        }
    }
}
