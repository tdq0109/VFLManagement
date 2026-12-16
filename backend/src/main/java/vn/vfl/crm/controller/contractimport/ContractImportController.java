package vn.vfl.crm.controller.contractimport;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.contractimport.ContractImportViews;
import vn.vfl.crm.service.contractimport.ContractImportHistoryService;
import vn.vfl.crm.service.contractimport.ContractImportPreviewService;
import vn.vfl.crm.service.contractimport.ContractImportService;

/**
 * Contract import from the "DOANH SỐ" sheet. Contract: {@code frontend/src/features/contract-import/api.ts}.
 *
 * <ul>
 *   <li>POST /contract-imports/preview — check the rows; writes nothing.</li>
 *   <li>POST /contract-imports/commit — check again and write: one contract per group, each in its own
 *       transaction; returns the result of every group and saves the import in the history.</li>
 *   <li>GET /contract-imports/batches?locationId&amp;page&amp;pageSize — past imports of a club, newest first.</li>
 *   <li>GET /contract-imports/batches/{id} — one past import: rows as sent and result per group.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/contract-imports")
public class ContractImportController {

    private final ContractImportPreviewService preview;
    private final ContractImportService importer;
    private final ContractImportHistoryService history;

    public ContractImportController(ContractImportPreviewService preview, ContractImportService importer,
                                    ContractImportHistoryService history) {
        this.preview = preview;
        this.importer = importer;
        this.history = history;
    }

    @PostMapping("/preview")
    public ContractImportViews.Preview preview(@RequestBody ContractImportViews.PreviewRequest req) {
        return preview.preview(req);
    }

    @PostMapping("/commit")
    public ContractImportViews.CommitResult commit(@RequestBody ContractImportViews.CommitRequest req) {
        return importer.commit(req);
    }

    @GetMapping("/batches")
    public ContractImportViews.Paged<ContractImportViews.BatchSummary> batches(
            @RequestParam(required = false) Long locationId, @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer pageSize) {
        return history.list(locationId, page, pageSize);
    }

    @GetMapping("/batches/{id}")
    public ContractImportViews.BatchDetail batch(@PathVariable Long id) {
        return history.detail(id);
    }
}
