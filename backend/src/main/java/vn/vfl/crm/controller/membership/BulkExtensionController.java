package vn.vfl.crm.controller.membership;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.common.Paged;
import vn.vfl.crm.dto.membership.BulkExtensionViews;
import vn.vfl.crm.service.membership.BulkExtensionService;

/**
 * Bulk extension (bug log #40), admin only.
 *
 * <ul>
 *   <li>POST /api/v1/bulk-extensions/preview — how many packages the order would extend now</li>
 *   <li>POST /api/v1/bulk-extensions — run the order</li>
 *   <li>GET  /api/v1/bulk-extensions — past orders, newest first</li>
 *   <li>POST /api/v1/bulk-extensions/{id}/revert — take the days back</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/bulk-extensions")
@RequiredArgsConstructor
public class BulkExtensionController {

    private final BulkExtensionService service;

    @PostMapping("/preview")
    public BulkExtensionViews.Preview preview(@RequestBody BulkExtensionViews.Input body) {
        return service.preview(body);
    }

    @PostMapping
    public BulkExtensionViews.BulkExtension run(@RequestBody BulkExtensionViews.Input body) {
        return service.run(body);
    }

    @GetMapping
    public Paged<BulkExtensionViews.BulkExtension> list(@RequestParam(required = false) Integer page,
                                                        @RequestParam(required = false) Integer pageSize) {
        return service.list(page, pageSize);
    }

    @PostMapping("/{id}/revert")
    public BulkExtensionViews.BulkExtension revert(@PathVariable String id,
                                                   @RequestBody BulkExtensionViews.RevertInput body) {
        return service.revert(id, body);
    }
}
