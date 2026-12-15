package vn.vfl.crm.controller.push;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.push.PushViews;
import vn.vfl.crm.service.push.PushService;

/**
 * Web Push devices of the signed-in user. Contract: {@code frontend/src/features/push/api.ts}.
 *
 * <ul>
 *   <li>GET /me/push/config — whether push is on, and the VAPID public key.</li>
 *   <li>POST /me/push/subscriptions — save this device; POST /me/push/subscriptions/remove — turn it off.</li>
 *   <li>POST /me/push/test — send myself a test notification.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/me/push")
public class PushController {

    private final PushService push;

    public PushController(PushService push) {
        this.push = push;
    }

    @GetMapping("/config")
    public PushViews.Config config() {
        return push.config();
    }

    @PostMapping("/subscriptions")
    public PushViews.Result subscribe(@RequestBody PushViews.SubscriptionInput in) {
        return push.subscribe(in);
    }

    @PostMapping("/subscriptions/remove")
    public PushViews.Result unsubscribe(@RequestBody PushViews.EndpointInput in) {
        return push.unsubscribe(in);
    }

    @PostMapping("/test")
    public PushViews.Result test() {
        return push.test();
    }
}
