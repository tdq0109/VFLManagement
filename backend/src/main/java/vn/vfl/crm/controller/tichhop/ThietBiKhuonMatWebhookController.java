package vn.vfl.crm.controller.tichhop;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.khuonmat.KhuonMatViews.KetQuaNhan;
import vn.vfl.crm.service.khuonmat.LenhKhuonMatBridge;
import vn.vfl.crm.service.khuonmat.ThietBiKhuonMatGhi;
import vn.vfl.crm.service.khuonmat.ThietBiKhuonMatNhan;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * Webhook của face-bridge (máy Dahahi DAH1017 → MQTT → bridge trong LAN CLB → đây). Không JWT: xác thực bằng
 * {@code X-Signature: sha256=<hex>} = HMAC-SHA256(thân request NGUYÊN BYTE, {@code CRM_FACE_WEBHOOK_SECRET}).
 *
 * <p>Sai / thiếu chữ ký → 401 (lỗi cấu hình: bridge dừng hàng đợi và log rõ). Mọi kết quả nghiệp vụ → 200.
 * Lỗi tạm thời → 503 để bridge gửi lại. Xem {@link ThietBiKhuonMatNhan}.
 *
 * <p>Đường này đi thẳng Caddy → backend (không qua proxy Next) để giữ nguyên byte của thân.
 */
@RestController
@RequestMapping("/api/v1/tich-hop/thiet-bi-khuon-mat")
@Slf4j
public class ThietBiKhuonMatWebhookController {

    /** Giới hạn thân: sự kiện thật ~1–2 KB (không kèm ảnh); ảnh base64 tuỳ chọn ~12 KB. */
    static final int THAN_TOI_DA = 512 * 1024;
    /** Lệch đồng hồ tối đa giữa PC bridge và CRM cho đường lấy lệnh (chống phát lại thân đã ký). */
    static final long LECH_GIAY_TOI_DA = 300;

    private final ThietBiKhuonMatNhan nhan;
    private final LenhKhuonMatBridge lenh;
    private final ObjectMapper json;
    private final String secret;

    public ThietBiKhuonMatWebhookController(ThietBiKhuonMatNhan nhan, LenhKhuonMatBridge lenh, ObjectMapper json,
                                            @Value("${app.face-webhook.secret:}") String secret) {
        this.nhan = nhan;
        this.lenh = lenh;
        this.json = json;
        this.secret = secret == null ? "" : secret.trim();
    }

    @PostMapping("/su-kien")
    public ResponseEntity<KetQuaNhan> suKien(@RequestBody(required = false) byte[] body,
                                             @RequestHeader(value = "X-Signature", required = false) String chuKy,
                                             @RequestHeader(value = "X-Event-Kind", required = false) String loai) {
        if (secret.isEmpty()) {
            log.error("Webhook khuôn mặt bị từ chối: backend chưa đặt CRM_FACE_WEBHOOK_SECRET");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(KetQuaNhan.chi("unauthorized",
                    "CRM chưa cấu hình khoá webhook"));
        }
        byte[] than = body == null ? new byte[0] : body;
        if (than.length > THAN_TOI_DA) {
            return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(KetQuaNhan.chi("too_large", "Thân quá lớn"));
        }
        if (!dungChuKy(secret, than, chuKy)) {
            log.warn("Webhook khuôn mặt: chữ ký sai hoặc thiếu ({} byte, loại {})", than.length, loai);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(KetQuaNhan.chi("unauthorized", "Chữ ký không hợp lệ"));
        }
        return nhan.nhan(loai, than);
    }

    /**
     * V61 — bridge hỏi lệnh đăng ký khuôn mặt đang chờ. Thân {@code {"device_sns":["2568049"],"max":3,"ts":<epoch giây>}},
     * ký như webhook. Trả {@code {"commands":[{id, deviceSn, operator, info}]}} — lệnh trả ra đã chuyển {@code sent}.
     */
    @PostMapping("/lenh/lay")
    public ResponseEntity<Map<String, Object>> layLenh(@RequestBody(required = false) byte[] body,
                                                       @RequestHeader(value = "X-Signature", required = false) String chuKy) {
        JsonNode goc = docCoKy(body, chuKy);
        if (goc == null) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "unauthorized"));
        int toiDa = goc.path("max").asInt(3);
        List<LenhKhuonMatBridge.LenhChoBridge> ra = new ArrayList<>();
        for (JsonNode s : goc.path("device_sns")) {
            String sn = s.asText("").trim();
            if (sn.isEmpty()) continue;
            ThietBiKhuonMatGhi.May may = nhan.traMay(sn);
            if (may == null || !may.active()) continue;
            ra.addAll(lenh.lay(may, toiDa));
        }
        return ResponseEntity.ok(Map.of("commands", ra));
    }

    /**
     * V61 — bridge báo kết quả một lệnh: {@code {"id":"12","device_sn":"…","ok":true,"code":"200","detail":"…",
     * "person_id":"713","ts":…}}. Lệnh không còn ở trạng thái {@code sent} → 200 kèm {@code status: ignored}.
     */
    @PostMapping("/lenh/ket-qua")
    public ResponseEntity<Map<String, Object>> ketQuaLenh(@RequestBody(required = false) byte[] body,
                                                          @RequestHeader(value = "X-Signature", required = false) String chuKy) {
        JsonNode goc = docCoKy(body, chuKy);
        if (goc == null) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "unauthorized"));
        String sn = goc.path("device_sn").asText("").trim();
        long id = goc.path("id").asLong(0);
        ThietBiKhuonMatGhi.May may = sn.isEmpty() ? null : nhan.traMay(sn);
        if (may == null || id <= 0) return ResponseEntity.ok(Map.of("status", "ignored"));
        String s = lenh.ketQua(may, id, goc.path("ok").asBoolean(false), text(goc, "code"), text(goc, "detail"),
                text(goc, "person_id"), text(goc, "photo"));
        return ResponseEntity.ok(Map.of("status", s == null ? "ignored" : s));
    }

    /** Kiểm khoá, kích thước, chữ ký và {@code ts} (lệch tối đa {@value #LECH_GIAY_TOI_DA} giây). Sai → null. */
    private JsonNode docCoKy(byte[] body, String chuKy) {
        byte[] than = body == null ? new byte[0] : body;
        if (secret.isEmpty() || than.length > THAN_TOI_DA || !dungChuKy(secret, than, chuKy)) {
            log.warn("Bridge lấy lệnh khuôn mặt: chữ ký sai / thiếu hoặc CRM chưa đặt CRM_FACE_WEBHOOK_SECRET");
            return null;
        }
        try {
            JsonNode goc = json.readTree(than);
            long ts = goc.path("ts").asLong(0);
            if (Math.abs(System.currentTimeMillis() / 1000 - ts) > LECH_GIAY_TOI_DA) {
                log.warn("Bridge lấy lệnh khuôn mặt: ts lệch quá {} giây (đồng hồ PC bridge sai?)", LECH_GIAY_TOI_DA);
                return null;
            }
            return goc;
        } catch (java.io.IOException e) {
            return null;
        }
    }

    private static String text(JsonNode n, String f) {
        JsonNode v = n.get(f);
        return v == null || v.isNull() ? null : v.asText();
    }

    /** So chữ ký thời gian hằng ({@link MessageDigest#isEqual}). Chấp nhận có hoặc không tiền tố {@code sha256=}. */
    public static boolean dungChuKy(String secret, byte[] than, String header) {
        if (header == null || header.isBlank()) return false;
        String hex = header.trim();
        if (hex.regionMatches(true, 0, "sha256=", 0, 7)) hex = hex.substring(7);
        byte[] gui;
        try {
            gui = HexFormat.of().parseHex(hex.toLowerCase());
        } catch (IllegalArgumentException e) {
            return false;
        }
        return MessageDigest.isEqual(hmac(secret, than), gui);
    }

    public static byte[] hmac(String secret, byte[] than) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(than);
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException("Không tính được HMAC-SHA256", e);
        }
    }
}
