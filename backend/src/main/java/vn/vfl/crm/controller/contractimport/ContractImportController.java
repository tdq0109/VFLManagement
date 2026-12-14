package vn.vfl.crm.controller.contractimport;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.contractimport.ContractImportViews;
import vn.vfl.crm.service.contractimport.ContractImportPreviewService;

/**
 * Contract import from the "DOANH SỐ" sheet. Contract: {@code frontend/src/features/contract-import/api.ts}.
 *
 * <ul>
 *   <li>POST /contract-imports/preview — check the rows; writes nothing.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/contract-imports")
public class ContractImportController {

    private final ContractImportPreviewService preview;

    public ContractImportController(ContractImportPreviewService preview) {
        this.preview = preview;
    }

    @PostMapping("/preview")
    public ContractImportViews.Preview preview(@RequestBody ContractImportViews.PreviewRequest req) {
        return preview.preview(req);
    }
}
