package vn.vfl.crm.dto.push;

/** Request / response shapes of the push endpoints. Contract: frontend/src/features/push/api.ts. */
public final class PushViews {

    private PushViews() {}

    /** enabled = the server has VAPID keys; publicKey is the applicationServerKey for PushManager.subscribe. */
    public record Config(boolean enabled, String publicKey) {}

    public record Keys(String p256dh, String auth) {}

    /** The browser's PushSubscription.toJSON() plus the user agent. */
    public record SubscriptionInput(String endpoint, Keys keys, String userAgent) {}

    public record EndpointInput(String endpoint) {}

    public record Result(boolean ok) {}
}
