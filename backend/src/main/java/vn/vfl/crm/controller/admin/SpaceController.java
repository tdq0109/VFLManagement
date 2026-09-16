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
import vn.vfl.crm.service.admin.SpaceService;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class SpaceController {

    private final SpaceService spaceService;

    @PostMapping("/spaces")
    public ResponseEntity<ApiResponse<SpaceResponse>> create(@Valid @RequestBody CreateSpaceRequest req) {
        return ResponseEntity.ok(ApiResponse.ok(spaceService.create(req)));
    }

    @GetMapping("/branches/{branchId}/spaces")
    public ResponseEntity<ApiResponse<PageResponse<SpaceResponse>>> listByBranch(
            @PathVariable Long branchId, @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(ApiResponse.ok(PageResponse.of(spaceService.listByBranch(branchId, pageable))));
    }
}
