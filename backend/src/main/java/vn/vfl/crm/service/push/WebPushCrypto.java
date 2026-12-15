package vn.vfl.crm.service.push;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPrivateKeySpec;
import java.security.spec.ECPublicKeySpec;
import java.util.Arrays;
import java.util.Base64;

/**
 * Web Push message encryption (RFC 8291, aes128gcm) and VAPID authorization (RFC 8292), with the JDK only.
 *
 * <p>Keys use the browser formats: a public key is the 65-byte uncompressed P-256 point, a private key the
 * 32-byte scalar, both base64url without padding.
 */
public final class WebPushCrypto {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int RECORD_SIZE = 4096;
    private static final ECParameterSpec P256 = p256();

    private WebPushCrypto() {}

    /** A VAPID key pair in browser format: [publicKey, privateKey]. */
    public static String[] generateVapidKeys() throws GeneralSecurityException {
        KeyPair kp = newKeyPair();
        return new String[] {b64(encodePoint((ECPublicKey) kp.getPublic())),
                b64(fixed(((ECPrivateKey) kp.getPrivate()).getS(), 32))};
    }

    /** Encrypt {@code payload} for a subscription; the result is the full request body (header + one record). */
    public static byte[] encrypt(byte[] payload, String p256dh, String auth) throws GeneralSecurityException {
        byte[] uaPublic = unb64(p256dh);
        byte[] authSecret = unb64(auth);
        ECPublicKey ua = decodePoint(uaPublic);
        KeyPair as = newKeyPair();
        byte[] asPublic = encodePoint((ECPublicKey) as.getPublic());

        KeyAgreement ka = KeyAgreement.getInstance("ECDH");
        ka.init(as.getPrivate());
        ka.doPhase(ua, true);
        byte[] ecdhSecret = ka.generateSecret();

        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        byte[][] keyNonce = deriveKeyNonce(ecdhSecret, authSecret, uaPublic, asPublic, salt);

        byte[] plain = Arrays.copyOf(payload, payload.length + 1);
        plain[payload.length] = 0x02; // last-record delimiter, no padding
        if (plain.length + 16 > RECORD_SIZE - 86) {
            throw new IllegalArgumentException("Push payload too large");
        }
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(keyNonce[0], "AES"), new GCMParameterSpec(128, keyNonce[1]));
        byte[] cipher = c.doFinal(plain);

        ByteBuffer out = ByteBuffer.allocate(16 + 4 + 1 + asPublic.length + cipher.length);
        out.put(salt).putInt(RECORD_SIZE).put((byte) asPublic.length).put(asPublic).put(cipher);
        return out.array();
    }

    /** {@code [contentEncryptionKey(16), nonce(12)]} per RFC 8291 §3.4 and RFC 8188 §2.2. Package-visible for tests. */
    static byte[][] deriveKeyNonce(byte[] ecdhSecret, byte[] authSecret, byte[] uaPublic, byte[] asPublic, byte[] salt)
            throws GeneralSecurityException {
        byte[] prkKey = hmac(authSecret, ecdhSecret);
        byte[] keyInfo = concat("WebPush: info".getBytes(StandardCharsets.US_ASCII), new byte[] {0}, uaPublic, asPublic,
                new byte[] {1});
        byte[] ikm = hmac(prkKey, keyInfo);
        byte[] prk = hmac(salt, ikm);
        byte[] cek = Arrays.copyOf(hmac(prk, concat("Content-Encoding: aes128gcm".getBytes(StandardCharsets.US_ASCII),
                new byte[] {0, 1})), 16);
        byte[] nonce = Arrays.copyOf(hmac(prk, concat("Content-Encoding: nonce".getBytes(StandardCharsets.US_ASCII),
                new byte[] {0, 1})), 12);
        return new byte[][] {cek, nonce};
    }

    /**
     * The {@code Authorization} header value: {@code vapid t=<JWT>, k=<public key>}. {@code audience} is the
     * origin of the push endpoint; the token is valid for 12 hours.
     */
    public static String vapidAuthorization(String audience, String subject, String publicKey, String privateKey,
                                            long nowEpochSeconds) throws GeneralSecurityException {
        String header = b64("{\"typ\":\"JWT\",\"alg\":\"ES256\"}".getBytes(StandardCharsets.UTF_8));
        String claims = b64(("{\"aud\":\"" + json(audience) + "\",\"exp\":" + (nowEpochSeconds + 12 * 3600)
                + ",\"sub\":\"" + json(subject) + "\"}").getBytes(StandardCharsets.UTF_8));
        String signingInput = header + "." + claims;
        Signature s = Signature.getInstance("SHA256withECDSA");
        s.initSign(privateKey(privateKey));
        s.update(signingInput.getBytes(StandardCharsets.US_ASCII));
        String jwt = signingInput + "." + b64(derToRaw(s.sign()));
        return "vapid t=" + jwt + ", k=" + publicKey;
    }

    // ---------------------------------------------------------------------------------------------------------

    static ECPrivateKey privateKey(String b64) throws GeneralSecurityException {
        return (ECPrivateKey) KeyFactory.getInstance("EC")
                .generatePrivate(new ECPrivateKeySpec(new BigInteger(1, unb64(b64)), P256));
    }

    static ECPublicKey decodePoint(byte[] p) throws GeneralSecurityException {
        if (p.length != 65 || p[0] != 0x04) throw new GeneralSecurityException("Not an uncompressed P-256 point");
        ECPoint w = new ECPoint(new BigInteger(1, Arrays.copyOfRange(p, 1, 33)), new BigInteger(1, Arrays.copyOfRange(p, 33, 65)));
        return (ECPublicKey) KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(w, P256));
    }

    static byte[] encodePoint(ECPublicKey k) {
        return concat(new byte[] {4}, fixed(k.getW().getAffineX(), 32), fixed(k.getW().getAffineY(), 32));
    }

    static KeyPair newKeyPair() throws GeneralSecurityException {
        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(new ECGenParameterSpec("secp256r1"), RANDOM);
        return g.generateKeyPair();
    }

    /** DER ECDSA signature → JOSE 64-byte R||S. */
    static byte[] derToRaw(byte[] der) {
        int i = 2;
        if ((der[1] & 0x80) != 0) i += der[1] & 0x7f;
        int rLen = der[i + 1];
        byte[] r = Arrays.copyOfRange(der, i + 2, i + 2 + rLen);
        i = i + 2 + rLen;
        int sLen = der[i + 1];
        byte[] s = Arrays.copyOfRange(der, i + 2, i + 2 + sLen);
        return concat(fixed(new BigInteger(1, r), 32), fixed(new BigInteger(1, s), 32));
    }

    static byte[] hmac(byte[] key, byte[] data) throws GeneralSecurityException {
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(key, "HmacSHA256"));
        return m.doFinal(data);
    }

    static byte[] fixed(BigInteger v, int len) {
        byte[] b = v.toByteArray();
        if (b.length == len) return b;
        byte[] out = new byte[len];
        if (b.length > len) System.arraycopy(b, b.length - len, out, 0, len);
        else System.arraycopy(b, 0, out, len - b.length, b.length);
        return out;
    }

    static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (byte[] p : parts) o.writeBytes(p);
        return o.toByteArray();
    }

    static String b64(byte[] b) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    static byte[] unb64(String s) {
        return Base64.getUrlDecoder().decode(s.strip().replace('+', '-').replace('/', '_').replace("=", ""));
    }

    private static String json(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static ECParameterSpec p256() {
        try {
            AlgorithmParameters p = AlgorithmParameters.getInstance("EC");
            p.init(new ECGenParameterSpec("secp256r1"));
            return p.getParameterSpec(ECParameterSpec.class);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
