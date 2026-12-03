package vn.vfl.crm.service.hr;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import vn.vfl.crm.exception.ProblemException;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Mã hoá dữ liệu cá nhân nhạy cảm (CCCD) trước khi ghi vào cột *_encrypted.
 * AES-256-GCM, khoá lấy từ {@code app.pii.key} (Base64 32 byte, nên đặt qua biến môi trường
 * APP_PII_KEY). Chuỗi lưu: "v1:" + Base64(iv 12 byte ‖ ciphertext+tag).
 *
 * Chưa cấu hình khoá thì từ chối ghi (503) thay vì lưu chữ thường; giá trị cũ không có tiền tố
 * "v1:" coi như chưa mã hoá và đọc nguyên văn.
 */
@Component
public class PiiCipher {

    private static final String PREFIX = "v1:";
    private static final int IV = 12;
    private static final int TAG_BITS = 128;

    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public PiiCipher(@Value("${app.pii.key:}") String base64Key) {
        SecretKeySpec k = null;
        if (base64Key != null && !base64Key.isBlank()) {
            byte[] raw = Base64.getDecoder().decode(base64Key.trim());
            if (raw.length != 32) throw new IllegalStateException("app.pii.key phải là 32 byte (Base64).");
            k = new SecretKeySpec(raw, "AES");
        }
        this.key = k;
    }

    public boolean sanSang() {
        return key != null;
    }

    public String maHoa(String plain) {
        if (plain == null) return null;
        if (key == null) {
            throw new ProblemException(503, "Chưa cấu hình khoá mã hoá dữ liệu cá nhân (app.pii.key) — chưa lưu được CCCD.");
        }
        try {
            byte[] iv = new byte[IV];
            random.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] ct = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            return PREFIX + Base64.getEncoder().encodeToString(ByteBuffer.allocate(IV + ct.length).put(iv).put(ct).array());
        } catch (Exception e) {
            throw new IllegalStateException("Không mã hoá được dữ liệu cá nhân", e);
        }
    }

    /**
     * Keyed hash (HMAC-SHA256, hex) for exact-match lookups such as duplicate ID numbers, so the
     * plain number never has to be stored or compared.
     */
    public String bam(String plain) {
        if (plain == null) return null;
        if (key == null) {
            throw new ProblemException(503, "Chưa cấu hình khoá mã hoá dữ liệu cá nhân (app.pii.key) — chưa lưu được CCCD.");
        }
        try {
            javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.getEncoded(), "HmacSHA256"));
            return java.util.HexFormat.of().formatHex(mac.doFinal(plain.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("Không băm được dữ liệu cá nhân", e);
        }
    }

    public String giaiMa(String stored) {
        if (stored == null) return null;
        if (!stored.startsWith(PREFIX)) return stored;
        if (key == null) return null;
        try {
            byte[] all = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, all, 0, IV));
            return new String(c.doFinal(all, IV, all.length - IV), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }
}
