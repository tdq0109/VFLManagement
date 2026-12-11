package vn.vfl.crm.service.push;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class WebPushCryptoTest {

    @Test
    @DisplayName("key derivation matches the RFC 8291 Appendix A test vector")
    void rfc8291Vector() throws Exception {
        byte[] uaPublic = WebPushCrypto.unb64("BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4");
        byte[] asPublic = WebPushCrypto.unb64("BP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A8");
        KeyAgreement ka = KeyAgreement.getInstance("ECDH");
        ka.init(WebPushCrypto.privateKey("yfWPiYE-n46HLnH0KqZOF1fJJU3MYrct3AELtAQ-oRw"));
        ka.doPhase(WebPushCrypto.decodePoint(uaPublic), true);
        byte[] ecdh = ka.generateSecret();
        assertThat(WebPushCrypto.b64(ecdh)).isEqualTo("kyrL1jIIOHEzg3sM2ZWRHDRB62YACZhhSlknJ672kSs");

        byte[][] keyNonce = WebPushCrypto.deriveKeyNonce(ecdh, WebPushCrypto.unb64("BTBZMqHH6r4Tts7J_aSIgg"), uaPublic,
                asPublic, WebPushCrypto.unb64("DGv6ra1nlYgDCS1FRnbzlw"));
        assertThat(WebPushCrypto.b64(keyNonce[0])).isEqualTo("oIhVW04MRdy2XN9CiKLxTg");
        assertThat(WebPushCrypto.b64(keyNonce[1])).isEqualTo("4h_95klXJ5E_qnoN");
    }

    @Test
    @DisplayName("an encrypted message decrypts with the browser's private key")
    void roundTrip() throws Exception {
        KeyPair ua = WebPushCrypto.newKeyPair();
        byte[] uaPublic = WebPushCrypto.encodePoint((ECPublicKey) ua.getPublic());
        byte[] auth = new byte[16];
        new SecureRandom().nextBytes(auth);
        String text = "{\"title\":\"Nhắc gửi nhật ký\"}";

        byte[] body = WebPushCrypto.encrypt(text.getBytes(StandardCharsets.UTF_8), WebPushCrypto.b64(uaPublic),
                WebPushCrypto.b64(auth));

        ByteBuffer in = ByteBuffer.wrap(body);
        byte[] salt = new byte[16];
        in.get(salt);
        assertThat(in.getInt()).isEqualTo(4096);
        byte[] asPublic = new byte[in.get()];
        in.get(asPublic);
        byte[] cipher = new byte[in.remaining()];
        in.get(cipher);
        KeyAgreement ka = KeyAgreement.getInstance("ECDH");
        ka.init(ua.getPrivate());
        ka.doPhase(WebPushCrypto.decodePoint(asPublic), true);
        byte[][] keyNonce = WebPushCrypto.deriveKeyNonce(ka.generateSecret(), auth, uaPublic, asPublic, salt);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(keyNonce[0], "AES"), new GCMParameterSpec(128, keyNonce[1]));
        byte[] plain = c.doFinal(cipher);

        assertThat(plain[plain.length - 1]).as("last-record delimiter").isEqualTo((byte) 2);
        assertThat(new String(plain, 0, plain.length - 1, StandardCharsets.UTF_8)).isEqualTo(text);
    }

    @Test
    @DisplayName("the VAPID token is an ES256 JWT for the push service origin, signed with the private key")
    void vapidToken() throws Exception {
        String[] keys = WebPushCrypto.generateVapidKeys();
        String header = WebPushCrypto.vapidAuthorization("https://fcm.googleapis.com", "mailto:ops@example.vn",
                keys[0], keys[1], 1_700_000_000L);
        assertThat(header).startsWith("vapid t=").endsWith(", k=" + keys[0]);
        String[] jwt = header.substring("vapid t=".length(), header.indexOf(", k=")).split("\\.");
        assertThat(new String(WebPushCrypto.unb64(jwt[1]), StandardCharsets.UTF_8))
                .contains("\"aud\":\"https://fcm.googleapis.com\"", "\"exp\":1700043200", "\"sub\":\"mailto:ops@example.vn\"");

        byte[] raw = WebPushCrypto.unb64(jwt[2]);
        assertThat(raw).hasSize(64);
        byte[] r = new BigInteger(1, Arrays.copyOf(raw, 32)).toByteArray();
        byte[] s = new BigInteger(1, Arrays.copyOfRange(raw, 32, 64)).toByteArray();
        byte[] der = WebPushCrypto.concat(new byte[] {0x30, (byte) (4 + r.length + s.length), 2, (byte) r.length}, r,
                new byte[] {2, (byte) s.length}, s);
        Signature v = Signature.getInstance("SHA256withECDSA");
        v.initVerify(WebPushCrypto.decodePoint(WebPushCrypto.unb64(keys[0])));
        v.update((jwt[0] + "." + jwt[1]).getBytes(StandardCharsets.US_ASCII));
        assertThat(v.verify(der)).isTrue();
    }

    @Test
    @DisplayName("only known push services are accepted as endpoints")
    void endpointAllowList() {
        assertThat(PushService.allowedEndpoint("https://fcm.googleapis.com/fcm/send/abc")).isTrue();
        assertThat(PushService.allowedEndpoint("https://web.push.apple.com/QGx")).isTrue();
        assertThat(PushService.allowedEndpoint("https://updates.push.services.mozilla.com/wpush/v2/x")).isTrue();
        assertThat(PushService.allowedEndpoint("http://fcm.googleapis.com/fcm/send/abc")).isFalse();
        assertThat(PushService.allowedEndpoint("https://evil.example/fcm.googleapis.com")).isFalse();
        assertThat(PushService.allowedEndpoint("https://169.254.169.254/latest")).isFalse();
        assertThat(PushService.allowedEndpoint("https://fcm.googleapis.com:8443/x")).isFalse();
    }
}
