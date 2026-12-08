package vn.vfl.crm.service.tien.online;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import vn.vfl.crm.exception.ProblemException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * MoMo (captureWallet, API v2): creates a payment and verifies the IPN callback.
 *
 * <p>Signature = HMAC-SHA256 over {@code key=value} pairs joined by {@code &} in a fixed order, keyed with
 * the merchant secret. Credentials come from configuration only.
 */
@Component
public class MomoClient {

    private final String partnerCode;
    private final String accessKey;
    private final String secretKey;
    private final String endpoint;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public MomoClient(@Value("${app.online-payment.momo.partner-code:}") String partnerCode,
                      @Value("${app.online-payment.momo.access-key:}") String accessKey,
                      @Value("${app.online-payment.momo.secret-key:}") String secretKey,
                      @Value("${app.online-payment.momo.endpoint:https://test-payment.momo.vn/v2/gateway/api/create}")
                      String endpoint,
                      ObjectMapper json) {
        this.partnerCode = partnerCode == null ? "" : partnerCode.trim();
        this.accessKey = accessKey == null ? "" : accessKey.trim();
        this.secretKey = secretKey == null ? "" : secretKey.trim();
        this.endpoint = endpoint;
        this.json = json;
    }

    public boolean isConfigured() {
        return !partnerCode.isEmpty() && !accessKey.isEmpty() && !secretKey.isEmpty();
    }

    /** Result of creating a payment: web link and QR content. */
    public record Created(String payUrl, String qrContent) {}

    public Created create(String orderId, long amountVnd, String orderInfo, String redirectUrl, String ipnUrl) {
        String raw = "accessKey=" + accessKey + "&amount=" + amountVnd + "&extraData=&ipnUrl=" + ipnUrl
                + "&orderId=" + orderId + "&orderInfo=" + orderInfo + "&partnerCode=" + partnerCode
                + "&redirectUrl=" + redirectUrl + "&requestId=" + orderId + "&requestType=captureWallet";
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("partnerCode", partnerCode);
        body.put("requestType", "captureWallet");
        body.put("ipnUrl", ipnUrl);
        body.put("redirectUrl", redirectUrl);
        body.put("orderId", orderId);
        body.put("amount", amountVnd);
        body.put("orderInfo", orderInfo);
        body.put("requestId", orderId);
        body.put("extraData", "");
        body.put("lang", "vi");
        body.put("signature", sign(secretKey, raw));
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(endpoint)).timeout(Duration.ofSeconds(20))
                    .header("Content-Type", "application/json; charset=UTF-8")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body), StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            JsonNode n = json.readTree(res.body());
            if (n.path("resultCode").asInt(-1) != 0 || n.path("payUrl").asText("").isEmpty()) {
                throw new ProblemException(502, "MoMo không tạo được giao dịch: " + n.path("message").asText("lỗi không rõ"),
                        null, "MOMO_CREATE_FAILED");
            }
            String qr = n.path("qrCodeUrl").asText("");
            return new Created(n.path("payUrl").asText(), qr.isEmpty() ? null : qr);
        } catch (ProblemException e) {
            throw e;
        } catch (Exception e) {
            throw new ProblemException(502, "Không kết nối được MoMo. Thử lại sau.", null, "MOMO_UNREACHABLE");
        }
    }

    /** True when the IPN {@code signature} matches the signed fields. */
    public boolean verifyIpn(JsonNode n) {
        String given = n.path("signature").asText("");
        if (given.isEmpty() || secretKey.isEmpty()) return false;
        String raw = "accessKey=" + accessKey
                + "&amount=" + n.path("amount").asText("")
                + "&extraData=" + n.path("extraData").asText("")
                + "&message=" + n.path("message").asText("")
                + "&orderId=" + n.path("orderId").asText("")
                + "&orderInfo=" + n.path("orderInfo").asText("")
                + "&orderType=" + n.path("orderType").asText("")
                + "&partnerCode=" + n.path("partnerCode").asText("")
                + "&payType=" + n.path("payType").asText("")
                + "&requestId=" + n.path("requestId").asText("")
                + "&responseTime=" + n.path("responseTime").asText("")
                + "&resultCode=" + n.path("resultCode").asText("")
                + "&transId=" + n.path("transId").asText("");
        return MessageDigest.isEqual(sign(secretKey, raw).getBytes(StandardCharsets.US_ASCII),
                given.toLowerCase(java.util.Locale.ROOT).getBytes(StandardCharsets.US_ASCII));
    }

    static String sign(String secret, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("Không ký được yêu cầu MoMo", e);
        }
    }
}
