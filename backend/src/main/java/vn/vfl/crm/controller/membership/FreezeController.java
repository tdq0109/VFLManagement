package vn.vfl.crm.controller.membership;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vn.vfl.crm.dto.common.ApiResponse;
import vn.vfl.crm.dto.membership.FreezeDecisionRequest;
import vn.vfl.crm.dto.membership.MembershipFreezeResponse;
import vn.vfl.crm.service.membership.MembershipFreezeService;

/**
 * Decisions on a freeze (BE-08).
 *
 * <p>Submission and listing live under the package at
 * {@code /api/v1/membership-plans/{id}/freezes}; a decision addresses the freeze itself, so it
 * gets its own route as locked by BE-00.
 */
@RestController
@RequestMapping("/api/v1/membership-freezes")
@RequiredArgsConstructor
public class FreezeController {

    private final MembershipFreezeService freezeService;

    @GetMapping("/{freezeId}")
    public ResponseEntity<ApiResponse<MembershipFreezeResponse>> getById(@PathVariable Long freezeId) {
        return ResponseEntity.ok(ApiResponse.ok(freezeService.getById(freezeId)));
    }

    @PostMapping("/{freezeId}/approve")
    public ResponseEntity<ApiResponse<MembershipFreezeResponse>> approve(
            @PathVariable Long freezeId,
            @Valid @RequestBody(required = false) FreezeDecisionRequest req) {
        return ResponseEntity.ok(ApiResponse.ok(freezeService.approve(freezeId, req)));
    }

    @PostMapping("/{freezeId}/reject")
    public ResponseEntity<ApiResponse<MembershipFreezeResponse>> reject(
            @PathVariable Long freezeId,
            @Valid @RequestBody(required = false) FreezeDecisionRequest req) {
        return ResponseEntity.ok(ApiResponse.ok(freezeService.reject(freezeId, req)));
    }

    /**
     * Mở lại sớm (MEM-06): khách quay lại trước ngày kết thúc khoá. Quyền {@code PACKAGE_RESUME}
     * (Lễ tân). Cộng đúng số ngày THỰC đã khoá; gọi lại khi gói đã mở → 409 RESUME_NOT_ALLOWED.
     */
    @PostMapping("/{freezeId}/resume")
    public ResponseEntity<ApiResponse<MembershipFreezeResponse>> resume(
            @PathVariable Long freezeId,
            @Valid @RequestBody(required = false) FreezeDecisionRequest req) {
        return ResponseEntity.ok(ApiResponse.ok(freezeService.resume(freezeId, req)));
    }

    @PostMapping("/{freezeId}/cancel")
    public ResponseEntity<ApiResponse<MembershipFreezeResponse>> cancel(
            @PathVariable Long freezeId,
            @Valid @RequestBody(required = false) FreezeDecisionRequest req) {
        return ResponseEntity.ok(ApiResponse.ok(freezeService.cancel(freezeId, req)));
    }
}
