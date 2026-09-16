package vn.vfl.crm.controller.admin;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vn.vfl.crm.dto.admin.*;
import vn.vfl.crm.dto.common.ApiResponse;
import vn.vfl.crm.dto.common.PageResponse;
import vn.vfl.crm.service.admin.BranchService;

@RestController
@RequestMapping("/api/v1/branches")
@RequiredArgsConstructor
public class BranchController {

    private final BranchService branchService;

    @PostMapping
    public ResponseEntity<ApiResponse<BranchResponse>> create(@Valid @RequestBody CreateBranchRequest req) {
        return ResponseEntity.ok(ApiResponse.ok(branchService.create(req)));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<PageResponse<BranchResponse>>> list(
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(ApiResponse.ok(PageResponse.of(branchService.list(pageable))));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<BranchResponse>> getById(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok(branchService.getById(id)));
    }

    @PatchMapping("/{id}")
    public ResponseEntity<ApiResponse<BranchResponse>> update(
            @PathVariable Long id, @RequestBody UpdateBranchRequest req) {
        return ResponseEntity.ok(ApiResponse.ok(branchService.update(id, req)));
    }
}
