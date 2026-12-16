package vn.vfl.crm.controller.lichpt;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.lichpt.FocViews;
import vn.vfl.crm.service.lichpt.FocGrantService;

import java.util.List;

/**
 * Company-gifted PT sessions (FOC, V87). Granting and adjusting need {@code PT_FOC_GRANT} at the club.
 *
 * <ul>
 *   <li>GET  /api/v1/pt-foc?customerId= — the customer's FOC packages, newest first</li>
 *   <li>POST /api/v1/pt-foc — grant FOC sessions (takes effect at once)</li>
 *   <li>PUT  /api/v1/pt-foc/{id}/sessions — change a FOC package's total sessions</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/pt-foc")
@RequiredArgsConstructor
public class FocGrantController {

    private final FocGrantService service;

    @GetMapping
    public List<FocViews.FocGrant> list(@RequestParam String customerId) {
        return service.listForCustomer(customerId);
    }

    @PostMapping
    public FocViews.FocGrant grant(@RequestBody FocViews.GrantInput body) {
        return service.grant(body);
    }

    @PutMapping("/{id}/sessions")
    public FocViews.FocGrant adjust(@PathVariable String id, @RequestBody FocViews.AdjustInput body) {
        return service.adjust(id, body);
    }
}
