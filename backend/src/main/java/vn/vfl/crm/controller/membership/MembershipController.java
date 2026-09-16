package vn.vfl.crm.controller.membership;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vn.vfl.crm.dto.common.ApiResponse;
import vn.vfl.crm.dto.common.PageResponse;
import vn.vfl.crm.dto.membership.*;
import vn.vfl.crm.entity.membership.MembershipFreeze;
import vn.vfl.crm.service.membership.*;

@RestController
@RequestMapping("/api/v1/memberships")
@RequiredArgsConstructor
public class MembershipController {

    private final MembershipGrantService grantService;
    private final MembershipActivationService activationService;
    private final MembershipFreezeService freezeService;

    @PostMapping("/grant")
    public ResponseEntity<ApiResponse<MembershipResponse>> grant(@Valid @RequestBody GrantRequest req) {
        return ResponseEntity.ok(ApiResponse.ok(grantService.grant(req)));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<PageResponse<MembershipResponse>>> list(
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(ApiResponse.ok(PageResponse.of(grantService.list(pageable))));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<MembershipResponse>> getById(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok(grantService.getById(id)));
    }

    @PostMapping("/{id}/activate")
    public ResponseEntity<ApiResponse<MembershipResponse>> activate(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok(activationService.activate(id)));
    }

    @PostMapping("/{id}/freezes")
    public ResponseEntity<ApiResponse<MembershipFreeze>> freeze(
            @PathVariable Long id, @Valid @RequestBody FreezeRequest req) {
        return ResponseEntity.ok(ApiResponse.ok(freezeService.requestFreeze(id, req)));
    }
}
