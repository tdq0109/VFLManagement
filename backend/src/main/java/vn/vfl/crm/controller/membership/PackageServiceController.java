package vn.vfl.crm.controller.membership;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.membership.PackageServiceViews;
import vn.vfl.crm.service.membership.PackageServiceQueryService;

import java.util.List;

/**
 * Package services on Bán hàng › Đơn phí dịch vụ (15/12/2026): transfers, upgrades and freezes in one list, and
 * the package search that starts one. Creating, approving and applying use the change-request and freeze
 * endpoints.
 */
@RestController
@RequestMapping("/api/v1/package-services")
@RequiredArgsConstructor
public class PackageServiceController {

    private final PackageServiceQueryService queries;

    @GetMapping
    public PackageServiceViews.Paged<PackageServiceViews.Row> list(
            @RequestParam(required = false) String locationId,
            @RequestParam(required = false) String kind,
            @RequestParam(defaultValue = "false") boolean pending,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize) {
        return queries.list(locationId, kind, pending, page, pageSize);
    }

    @GetMapping("/packages")
    public List<PackageServiceViews.PackageOption> packages(@RequestParam(required = false) String search,
                                                            @RequestParam(required = false) String locationId) {
        return queries.packages(search, locationId);
    }
}
