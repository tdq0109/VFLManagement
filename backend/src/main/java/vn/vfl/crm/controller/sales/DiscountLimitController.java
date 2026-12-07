package vn.vfl.crm.controller.sales;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.sales.DiscountLimitViews.DiscountLimits;
import vn.vfl.crm.dto.sales.DiscountLimitViews.DiscountLimitsInput;
import vn.vfl.crm.service.sales.giamtay.DiscountLimitService;

/**
 * Company discount limits.
 *
 * <ul>
 *   <li>{@code GET /api/v1/discount-limits} — current limits + {@code canEdit}</li>
 *   <li>{@code PUT /api/v1/discount-limits {selfApplyRate, ceilingRate}} — 403 unless ADMIN / DIRECTOR;
 *       400 with field errors when a rate is out of range</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/discount-limits")
public class DiscountLimitController {

    private final DiscountLimitService service;

    public DiscountLimitController(DiscountLimitService service) {
        this.service = service;
    }

    @GetMapping
    public DiscountLimits get() {
        return service.get();
    }

    @PutMapping
    public DiscountLimits save(@RequestBody(required = false) DiscountLimitsInput in) {
        return service.save(in);
    }
}
