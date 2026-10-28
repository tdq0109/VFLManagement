package vn.vfl.crm.controller.crm;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vn.vfl.crm.dto.common.ApiResponse;
import vn.vfl.crm.dto.common.PageResponse;
import vn.vfl.crm.dto.crm.*;
import vn.vfl.crm.service.crm.LeadService;

@RestController
@RequestMapping("/api/v1/leads")
@RequiredArgsConstructor
public class LeadController {

    private final LeadService leadService;

    @PostMapping
    public ResponseEntity<ApiResponse<LeadResponse>> create(@Valid @RequestBody CreateLeadRequest req) {
        return ResponseEntity.ok(ApiResponse.ok(leadService.createLead(req)));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<PageResponse<LeadResponse>>> list(
            @RequestParam(required = false) String stage,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(ApiResponse.ok(PageResponse.of(leadService.list(stage, pageable))));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<LeadResponse>> getById(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok(leadService.getById(id)));
    }

    @PostMapping("/{id}/stage")
    public ResponseEntity<ApiResponse<LeadResponse>> changeStage(
            @PathVariable Long id, @Valid @RequestBody StageChangeRequest req) {
        return ResponseEntity.ok(ApiResponse.ok(leadService.changeStage(id, req)));
    }

    @PostMapping("/{id}/owner-assignments")
    public ResponseEntity<ApiResponse<LeadResponse>> assignOwner(
            @PathVariable Long id, @RequestParam Long employeeId) {
        return ResponseEntity.ok(ApiResponse.ok(leadService.assignOwner(id, employeeId)));
    }
}
