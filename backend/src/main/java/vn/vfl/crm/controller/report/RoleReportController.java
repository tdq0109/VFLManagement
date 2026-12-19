package vn.vfl.crm.controller.report;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.common.Paged;
import vn.vfl.crm.service.report.RoleReportService;

/**
 * Role overview reports (bug log rows 42/43) — the Operations and Sales tabs of the Overview screen,
 * {@code features/tong-quan/roleReportApi.ts}. Dates are YYYY-MM-DD (default today); no locationId = every
 * club the viewer may report on.
 *
 * <ul>
 *   <li>GET /api/v1/role-reports/access?locationId — which tabs and seller table the viewer may see</li>
 *   <li>GET /api/v1/role-reports/operations?fromDate&amp;toDate&amp;locationId — operations figures</li>
 *   <li>GET /api/v1/role-reports/operations/{metric}?…&amp;page&amp;pageSize — the list behind one figure</li>
 *   <li>GET /api/v1/role-reports/sales?fromDate&amp;toDate&amp;locationId — club, Sale and PT tables</li>
 *   <li>GET /api/v1/role-reports/sales/sellers/{employeeId}?…&amp;page&amp;pageSize — one person's revenue lines</li>
 * </ul>
 *
 * No {@code @PreAuthorize}: REPORT_* permissions are checked per club in the service.
 */
@RestController
@RequestMapping("/api/v1/role-reports")
public class RoleReportController {

    private final RoleReportService service;

    public RoleReportController(RoleReportService service) {
        this.service = service;
    }

    @GetMapping("/access")
    public RoleReportService.Access access(@RequestParam(required = false) String locationId) {
        return service.access(locationId);
    }

    @GetMapping("/operations")
    public RoleReportService.Operations operations(@RequestParam(required = false) String fromDate,
                                                   @RequestParam(required = false) String toDate,
                                                   @RequestParam(required = false) String locationId) {
        return service.operations(fromDate, toDate, locationId);
    }

    @GetMapping("/operations/{metric}")
    public Paged<RoleReportService.DetailRow> operationsDetail(@PathVariable String metric,
                                                               @RequestParam(required = false) String fromDate,
                                                               @RequestParam(required = false) String toDate,
                                                               @RequestParam(required = false) String locationId,
                                                               @RequestParam(required = false) Integer page,
                                                               @RequestParam(required = false) Integer pageSize) {
        return service.operationsDetail(metric, fromDate, toDate, locationId, page, pageSize);
    }

    @GetMapping("/sales")
    public RoleReportService.Sales sales(@RequestParam(required = false) String fromDate,
                                         @RequestParam(required = false) String toDate,
                                         @RequestParam(required = false) String locationId) {
        return service.sales(fromDate, toDate, locationId);
    }

    @GetMapping("/sales/sellers/{employeeId}")
    public Paged<RoleReportService.SaleLine> sellerLines(@PathVariable Long employeeId,
                                                         @RequestParam(required = false) String fromDate,
                                                         @RequestParam(required = false) String toDate,
                                                         @RequestParam(required = false) String locationId,
                                                         @RequestParam(required = false) Integer page,
                                                         @RequestParam(required = false) Integer pageSize) {
        return service.sellerLines(employeeId, fromDate, toDate, locationId, page, pageSize);
    }
}
