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

    @PostMapping("/{freezeId}/cancel")
    public ResponseEntity<ApiResponse<MembershipFreezeResponse>> cancel(
            @PathVariable Long freezeId,
            @Valid @RequestBody(required = false) FreezeDecisionRequest req) {
        return ResponseEntity.ok(ApiResponse.ok(freezeService.cancel(freezeId, req)));
    }
}
