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
import vn.vfl.crm.service.crm.ActivityService;

@RestController
@RequestMapping("/api/v1/customers/{customerId}/activities")
@RequiredArgsConstructor
public class ActivityController {

    private final ActivityService activityService;

    @PostMapping
    public ResponseEntity<ApiResponse<ActivityResponse>> create(
            @PathVariable Long customerId, @Valid @RequestBody CreateActivityRequest req) {
        return ResponseEntity.ok(ApiResponse.ok(activityService.create(customerId, req)));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<PageResponse<ActivityResponse>>> list(
            @PathVariable Long customerId, @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(ApiResponse.ok(PageResponse.of(activityService.listByCustomer(customerId, pageable))));
    }

    @PostMapping("/{activityId}/complete")
    public ResponseEntity<ApiResponse<ActivityResponse>> complete(
            @PathVariable Long customerId, @PathVariable Long activityId,
            @RequestParam(required = false) String outcome) {
        return ResponseEntity.ok(ApiResponse.ok(activityService.complete(activityId, outcome)));
    }
}
