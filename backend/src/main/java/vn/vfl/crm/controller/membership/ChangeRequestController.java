package vn.vfl.crm.controller.membership;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vn.vfl.crm.dto.common.ApiResponse;
import vn.vfl.crm.dto.common.PageResponse;
import vn.vfl.crm.dto.membership.ChangeRequestDecisionCommand;
import vn.vfl.crm.dto.membership.ChangeRequestResponse;
import vn.vfl.crm.dto.membership.ChangeRequestSubmitCommand;
import vn.vfl.crm.service.membership.ChangeRequestService;
import vn.vfl.crm.service.membership.apply.ChangeRequestApplyDispatcher;

/**
 * Membership change requests (BE-09).
 *
 * <p>Approving records a decision only; applying is a separate command with its own
 * permission. A type with no registered handler is refused rather than reported as applied.
 */
@RestController
@RequestMapping("/api/v1/membership-change-requests")
@RequiredArgsConstructor
public class ChangeRequestController {

    private final ChangeRequestService changeRequestService;
    private final ChangeRequestApplyDispatcher applyDispatcher;
    private final vn.vfl.crm.service.membership.NangCapGoiService nangCapGoiService;

    @PostMapping
    public ResponseEntity<ApiResponse<ChangeRequestResponse>> submit(
            @Valid @RequestBody ChangeRequestSubmitCommand cmd) {
        return ResponseEntity.ok(ApiResponse.ok(changeRequestService.submit(cmd)));
    }

    /** Queue, scoped to the branches the caller may act at — rows and total alike. */
    @GetMapping
    public ResponseEntity<ApiResponse<PageResponse<ChangeRequestResponse>>> list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long membershipId,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(ApiResponse.ok(
                PageResponse.of(changeRequestService.list(status, membershipId, pageable))));
    }

    /** MEM-08: gói đích chọn được và số tiền khách phải bù. */
    @GetMapping("/upgrade-options")
    public ResponseEntity<ApiResponse<vn.vfl.crm.dto.membership.NangCapDtos.LuaChon>> upgradeOptions(
            @RequestParam Long membershipId) {
        return ResponseEntity.ok(ApiResponse.ok(nangCapGoiService.luaChon(membershipId)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<ChangeRequestResponse>> getById(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok(changeRequestService.getById(id)));
    }

    /** [BREAKING, registered by BE-00] reason moved from a query param into the body. */
    @PostMapping("/{id}/approve")
    public ResponseEntity<ApiResponse<ChangeRequestResponse>> approve(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) ChangeRequestDecisionCommand cmd) {
        return ResponseEntity.ok(ApiResponse.ok(changeRequestService.approve(id, cmd)));
    }

    @PostMapping("/{id}/reject")
    public ResponseEntity<ApiResponse<ChangeRequestResponse>> reject(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) ChangeRequestDecisionCommand cmd) {
        return ResponseEntity.ok(ApiResponse.ok(changeRequestService.reject(id, cmd)));
    }

    @PostMapping("/{id}/cancel")
    public ResponseEntity<ApiResponse<ChangeRequestResponse>> cancel(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) ChangeRequestDecisionCommand cmd) {
        return ResponseEntity.ok(ApiResponse.ok(changeRequestService.cancel(id, cmd)));
    }

    /**
     * Apply an approved request (BE-10A).
     *
     * <p>Needs {@code MEMBERSHIP_CHANGE_APPLY}, which is separate from requesting and from
     * approving. Idempotent: an already-applied request returns its result unchanged.
     */
    @PostMapping("/{id}/apply")
    public ResponseEntity<ApiResponse<ChangeRequestResponse>> apply(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok(applyDispatcher.apply(id)));
    }
}
