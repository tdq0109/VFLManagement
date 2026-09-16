package vn.vfl.crm.controller.access;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vn.vfl.crm.dto.access.*;
import vn.vfl.crm.dto.common.ApiResponse;
import vn.vfl.crm.entity.access.AccessToken;
import vn.vfl.crm.entity.access.AccessVisit;
import vn.vfl.crm.service.access.AccessTokenService;
import vn.vfl.crm.service.access.CheckInService;

import java.util.List;

@RestController
@RequestMapping("/api/v1/access")
@RequiredArgsConstructor
public class AccessController {

    private final AccessTokenService tokenService;
    private final CheckInService checkInService;

    @PostMapping("/tokens")
    public ResponseEntity<ApiResponse<AccessToken>> issueToken(@Valid @RequestBody TokenRequest req) {
        return ResponseEntity.ok(ApiResponse.ok(tokenService.issueToken(req)));
    }

    @DeleteMapping("/tokens/{id}")
    public ResponseEntity<ApiResponse<Void>> revokeToken(@PathVariable Long id) {
        tokenService.revokeToken(id);
        return ResponseEntity.ok(ApiResponse.ok(null, "Token revoked"));
    }

    @PostMapping("/check-in")
    public ResponseEntity<ApiResponse<CheckInResponse>> checkIn(@Valid @RequestBody CheckInRequest req) {
        return ResponseEntity.ok(ApiResponse.ok(checkInService.checkIn(req)));
    }

    @PostMapping("/check-out/{visitId}")
    public ResponseEntity<ApiResponse<Void>> checkOut(@PathVariable Long visitId) {
        checkInService.checkOut(visitId);
        return ResponseEntity.ok(ApiResponse.ok(null, "Checked out"));
    }

    @GetMapping("/active-visits")
    public ResponseEntity<ApiResponse<List<AccessVisit>>> activeVisits(@RequestParam Long branchId) {
        return ResponseEntity.ok(ApiResponse.ok(checkInService.activeVisits(branchId)));
    }
}
