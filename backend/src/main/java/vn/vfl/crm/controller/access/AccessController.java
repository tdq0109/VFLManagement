package vn.vfl.crm.controller.access;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vn.vfl.crm.dto.access.*;
import vn.vfl.crm.dto.common.ApiResponse;
import vn.vfl.crm.dto.common.PageResponse;
import vn.vfl.crm.service.access.AccessTokenService;
import vn.vfl.crm.service.access.CheckInService;

/**
 * Access: issuing credentials and operating the gate (BE-11).
 *
 * <p>A refused scan is a business outcome, not an HTTP error: {@code /check-in} returns 200
 * with {@code allowed = false} and a {@code reasonCode} the reception screen branches on.
 *
 * <p>No hardware is integrated. These endpoints take an already-scanned token value; wiring a
 * reader or a turnstile is out of scope for this ticket.
 */
@RestController
@RequestMapping("/api/v1/access")
@RequiredArgsConstructor
public class AccessController {

    private final AccessTokenService tokenService;
    private final CheckInService checkInService;

    @PostMapping("/tokens")
    public ResponseEntity<ApiResponse<AccessTokenResponse>> issueToken(
            @Valid @RequestBody TokenRequest req) {
        return ResponseEntity.ok(ApiResponse.ok(tokenService.issueToken(req)));
    }

    @DeleteMapping("/tokens/{id}")
    public ResponseEntity<ApiResponse<Void>> revokeToken(@PathVariable Long id) {
        tokenService.revokeToken(id);
        return ResponseEntity.ok(ApiResponse.ok(null, "Token revoked"));
    }

    @PostMapping("/check-in")
    public ResponseEntity<ApiResponse<CheckInResponse>> checkIn(
            @Valid @RequestBody CheckInRequest req) {
        return ResponseEntity.ok(ApiResponse.ok(checkInService.checkIn(req)));
    }

    /**
     * Idempotent: repeating it keeps the first checkout time and deducts nothing more.
     *
     * @deprecated SRS v2.1 CHK-05 (chốt 22/10/2026): bản đầu không có check-out. Luồng vào cửa tại quầy
     * ({@code /api/v1/check-in}) không gọi API này và không dùng luật ALREADY_INSIDE — quét lại trong
     * 30 phút báo DUPLICATE_CHECKIN, gói tính lượt trừ 1 lượt cho lần vào đầu trong ngày tại mỗi CLB.
     * Giữ lại cho bên gọi cũ.
     */
    @Deprecated(since = "đợt D")
    @PostMapping("/check-out/{visitId}")
    public ResponseEntity<ApiResponse<AccessVisitResponse>> checkOut(@PathVariable Long visitId) {
        return ResponseEntity.ok(ApiResponse.ok(checkInService.checkOut(visitId)));
    }

    @GetMapping("/active-visits")
    public ResponseEntity<ApiResponse<PageResponse<AccessVisitResponse>>> activeVisits(
            @RequestParam Long branchId,
            @PageableDefault(size = 50) Pageable pageable) {
        return ResponseEntity.ok(ApiResponse.ok(
                PageResponse.of(checkInService.activeVisits(branchId, pageable))));
    }

    /** Visit history for one member, newest first and paginated. */
    @GetMapping("/visits")
    public ResponseEntity<ApiResponse<PageResponse<AccessVisitResponse>>> history(
            @RequestParam Long memberId,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(ApiResponse.ok(
                PageResponse.of(checkInService.historyForMember(memberId, pageable))));
    }
}
