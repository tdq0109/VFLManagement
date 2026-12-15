package vn.vfl.crm.service.push;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;

/** Sends one encrypted Web Push message to one device and returns the HTTP status of the push service. */
@Component
public class PushSender {

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final String publicKey;
    private final String privateKey;
    private final String subject;

    public PushSender(@Value("${app.push.vapid-public-key:}") String publicKey,
                      @Value("${app.push.vapid-private-key:}") String privateKey,
                      @Value("${app.push.subject:}") String subject,
                      @Value("${app.online-payment.public-base-url:}") String publicBaseUrl) {
        this.publicKey = publicKey.strip();
        this.privateKey = privateKey.strip();
        /* RFC 8292: a mailto: or https: contact. Apple rejects a missing one. */
        this.subject = !subject.isBlank() ? subject.strip()
                : publicBaseUrl.startsWith("https://") ? publicBaseUrl.strip() : "mailto:noreply@localhost";
    }

    /** @return the push service status: 201 accepted; 404 / 410 the device is gone; others are failures. */
    public int send(String endpoint, String p256dh, String auth, byte[] payload) throws Exception {
        if (!PushService.allowedEndpoint(endpoint)) return 410;
        URI uri = URI.create(endpoint);
        String audience = uri.getScheme() + "://" + uri.getHost();
        HttpRequest req = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(15))
                .header("Content-Encoding", "aes128gcm")
                .header("Content-Type", "application/octet-stream")
                .header("TTL", "86400")
                .header("Urgency", "normal")
                .header("Authorization", WebPushCrypto.vapidAuthorization(audience, subject, publicKey, privateKey,
                        Instant.now().getEpochSecond()))
                .POST(HttpRequest.BodyPublishers.ofByteArray(WebPushCrypto.encrypt(payload, p256dh, auth)))
                .build();
        return http.send(req, HttpResponse.BodyHandlers.discarding()).statusCode();
    }
}
