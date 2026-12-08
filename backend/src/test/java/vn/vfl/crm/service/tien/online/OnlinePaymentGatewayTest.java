package vn.vfl.crm.service.tien.online;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class OnlinePaymentGatewayTest {

    private final VnpayClient vnpay = new VnpayClient("TMN123", "secret-key", "https://sandbox.example/pay");
    private final ObjectMapper json = new ObjectMapper();
    private final MomoClient momo = new MomoClient("PARTNER", "ACCESS", "momo-secret", "https://momo.example", json);

    private static Map<String, String> queryOf(String url) {
        Map<String, String> m = new HashMap<>();
        for (String kv : url.substring(url.indexOf('?') + 1).split("&")) {
            String[] p = kv.split("=", 2);
            m.put(p[0], URLDecoder.decode(p[1], StandardCharsets.US_ASCII));
        }
        return m;
    }

    @Test
    @DisplayName("VNPAY: URL tạo ra tự kiểm chữ ký đúng, amount nhân 100")
    void vnpayUrlVerifies() {
        OffsetDateTime now = OffsetDateTime.now();
        String url = vnpay.createUrl("VFL1-ABCDEFGH23", 1_500_000, "Thanh toan hop dong HD-1", "127.0.0.1",
                "https://crm.example/return", now, now.plusMinutes(15));
        Map<String, String> q = queryOf(url);
        assertThat(q.get("vnp_Amount")).isEqualTo("150000000");
        assertThat(q.get("vnp_TxnRef")).isEqualTo("VFL1-ABCDEFGH23");
        assertThat(vnpay.verify(q)).isTrue();
    }

    @Test
    @DisplayName("VNPAY: sửa số tiền hoặc thiếu chữ ký thì bị từ chối")
    void vnpayTamperRejected() {
        OffsetDateTime now = OffsetDateTime.now();
        Map<String, String> q = queryOf(vnpay.createUrl("VFL1-ABCDEFGH23", 1_000_000, "x", "127.0.0.1",
                "https://crm.example/return", now, now.plusMinutes(15)));
        Map<String, String> doi = new HashMap<>(q);
        doi.put("vnp_Amount", "100");
        assertThat(vnpay.verify(doi)).isFalse();
        Map<String, String> thieu = new HashMap<>(q);
        thieu.remove("vnp_SecureHash");
        assertThat(vnpay.verify(thieu)).isFalse();
    }

    @Test
    @DisplayName("VNPAY: chưa cấu hình khoá thì không bao giờ xác thực được")
    void vnpayUnconfiguredRejects() {
        VnpayClient trong = new VnpayClient("", "", "https://x");
        assertThat(trong.isConfigured()).isFalse();
        assertThat(trong.verify(Map.of("vnp_SecureHash", "abc", "vnp_Amount", "1"))).isFalse();
    }

    private JsonNode momoIpn(String amount, String resultCode, String secret) throws Exception {
        String raw = "accessKey=ACCESS&amount=" + amount + "&extraData=&message=Successful.&orderId=VFL1-ABCDEFGH23"
                + "&orderInfo=Thanh toan&orderType=momo_wallet&partnerCode=PARTNER&payType=qr&requestId=VFL1-ABCDEFGH23"
                + "&responseTime=1700000000000&resultCode=" + resultCode + "&transId=999";
        String sig = MomoClient.sign(secret, raw);
        return json.readTree("{\"partnerCode\":\"PARTNER\",\"orderId\":\"VFL1-ABCDEFGH23\",\"requestId\":\"VFL1-ABCDEFGH23\","
                + "\"amount\":" + amount + ",\"orderInfo\":\"Thanh toan\",\"orderType\":\"momo_wallet\",\"transId\":999,"
                + "\"resultCode\":" + resultCode + ",\"message\":\"Successful.\",\"payType\":\"qr\","
                + "\"responseTime\":1700000000000,\"extraData\":\"\",\"signature\":\"" + sig + "\"}");
    }

    @Test
    @DisplayName("MoMo: IPN đúng chữ ký được nhận, sai khoá hoặc sửa số tiền bị từ chối")
    void momoIpnVerification() throws Exception {
        assertThat(momo.verifyIpn(momoIpn("500000", "0", "momo-secret"))).isTrue();
        assertThat(momo.verifyIpn(momoIpn("500000", "0", "khoa-khac"))).isFalse();
        com.fasterxml.jackson.databind.node.ObjectNode doi = (com.fasterxml.jackson.databind.node.ObjectNode)
                momoIpn("500000", "0", "momo-secret");
        doi.put("amount", 1);
        assertThat(momo.verifyIpn(doi)).isFalse();
    }

    @Test
    @DisplayName("Mã giao dịch: tra đúng tenant, sai mẫu thì null")
    void referenceTenantLookup() {
        assertThat(OnlinePaymentIpnService.tenantOf("VFL12-ABCDEFGH23")).isEqualTo(12L);
        assertThat(OnlinePaymentIpnService.tenantOf("VFL-ABCDEFGH23")).isNull();
        assertThat(OnlinePaymentIpnService.tenantOf("12-ABCDEFGH23")).isNull();
        assertThat(OnlinePaymentIpnService.tenantOf("VFL12-abc; drop")).isNull();
        assertThat(OnlinePaymentIpnService.tenantOf(null)).isNull();
        assertThat(OnlinePaymentIpnService.tenantOf(OnlinePaymentService.newRef(7))).isEqualTo(7L);
    }
}
