package vn.vfl.crm.controller.membership;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vn.vfl.crm.dto.common.ApiResponse;
import vn.vfl.crm.dto.common.PageResponse;
import vn.vfl.crm.dto.membership.ChangeRequestDTO;
import vn.vfl.crm.entity.membership.MembershipChangeRequest;
import vn.vfl.crm.service.membership.ChangeRequestService;

@RestController
@RequestMapping("/api/v1/membership-change-requests")
@RequiredArgsConstructor
public class ChangeRequestController {

    private final ChangeRequestService changeRequestService;

    @PostMapping
    public ResponseEntity<ApiResponse<MembershipChangeRequest>> submit(@Valid @RequestBody ChangeRequestDTO req) {
        return ResponseEntity.ok(ApiResponse.ok(changeRequestService.submit(req)));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<PageResponse<MembershipChangeRequest>>> list(
            @RequestParam(required = false) String status,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(ApiResponse.ok(PageResponse.of(changeRequestService.list(status, pageable))));
    }

    @PostMapping("/{id}/approve")
    public ResponseEntity<ApiResponse<MembershipChangeRequest>> approve(
            @PathVariable Long id, @RequestParam(required = false) String reason) {
        return ResponseEntity.ok(ApiResponse.ok(changeRequestService.approve(id, reason)));
    }

    @PostMapping("/{id}/reject")
    public ResponseEntity<ApiResponse<MembershipChangeRequest>> reject(
            @PathVariable Long id, @RequestParam String reason) {
        return ResponseEntity.ok(ApiResponse.ok(changeRequestService.reject(id, reason)));
    }
}
