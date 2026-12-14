package vn.vfl.crm.controller.contractimport;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.contractimport.ContractImportViews;
import vn.vfl.crm.service.contractimport.ContractImportPreviewService;
import vn.vfl.crm.service.contractimport.ContractImportService;

/**
 * Contract import from the "DOANH SỐ" sheet. Contract: {@code frontend/src/features/contract-import/api.ts}.
 *
 * <ul>
 *   <li>POST /contract-imports/preview — check the rows; writes nothing.</li>
 *   <li>POST /contract-imports/commit — check again and write: one contract per group, each in its own
 *       transaction; returns the result of every group.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/contract-imports")
public class ContractImportController {

    private final ContractImportPreviewService preview;
    private final ContractImportService importer;

    public ContractImportController(ContractImportPreviewService preview, ContractImportService importer) {
        this.preview = preview;
        this.importer = importer;
    }

    @PostMapping("/preview")
    public ContractImportViews.Preview preview(@RequestBody ContractImportViews.PreviewRequest req) {
        return preview.preview(req);
    }

    @PostMapping("/commit")
    public ContractImportViews.CommitResult commit(@RequestBody ContractImportViews.CommitRequest req) {
        return importer.commit(req);
    }
}
