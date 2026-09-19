package vn.vfl.crm.controller.hoivien;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vn.vfl.crm.dto.hoivien.*;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import vn.vfl.crm.dto.common.ApiResponse;
import vn.vfl.crm.dto.common.PageResponse;
import vn.vfl.crm.dto.membership.MembershipResponse;
import vn.vfl.crm.service.hoivien.HoiVienService;
import vn.vfl.crm.service.membership.MembershipPackageService;

/**
 * Member profile (hồ sơ hội viên) endpoints.
 *
 * <p>{@code /api/v1/memberships} is the <strong>profile</strong> resource; the membership
 * package lives at {@code /api/v1/membership-plans}. The route and the flat
 * {@code HoiVienPageResponse} envelope are locked by BE-00 and unchanged here.
 *
 * <p>Permission and branch scope are enforced in the service for every operation, including
 * list without a {@code locationId} — the controller never decides access.
 */
@RestController
@RequestMapping("/api/v1/memberships")
@RequiredArgsConstructor
public class HoiVienController {

    private final HoiVienService hoiVienService;
    private final MembershipPackageService packageService;

    @GetMapping
    public ResponseEntity<HoiVienPageResponse> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String locationId) {
        return ResponseEntity.ok(hoiVienService.list(search, status, locationId, page, pageSize));
    }

    @GetMapping("/{id}")
    public ResponseEntity<HoiVienResponse> getById(@PathVariable Long id) {
        return ResponseEntity.ok(hoiVienService.getById(id));
    }

    /**
     * Manual creation — currently refused with 422 {@code POLICY_NOT_CONFIGURED} because
     * policy P01 is open. Kept mapped so the refusal is explicit and machine-readable rather
     * than a 404 or a silently different route.
     */
    @PostMapping
    public ResponseEntity<HoiVienResponse> create(@Valid @RequestBody HoiVienCreateRequest req) {
        return ResponseEntity.ok(hoiVienService.create(req));
    }

    @PutMapping("/{id}")
    public ResponseEntity<HoiVienResponse> update(
            @PathVariable Long id,
            @Valid @RequestBody HoiVienUpdateRequest req) {
        return ResponseEntity.ok(hoiVienService.update(id, req));
    }

    @PatchMapping("/{id}/status")
    public ResponseEntity<HoiVienResponse> changeStatus(
            @PathVariable Long id,
            @Valid @RequestBody HoiVienStatusRequest req) {
        return ResponseEntity.ok(hoiVienService.changeStatus(id, req));
    }

    /**
     * Packages this member can use: bought by their customer, plus those they participate in.
     * A shared package appears once, not once per participant (BE-07).
     */
    @GetMapping("/{id}/plans")
    public ResponseEntity<ApiResponse<PageResponse<MembershipResponse>>> plans(
            @PathVariable Long id,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(ApiResponse.ok(
                PageResponse.of(packageService.listForMember(id, pageable))));
    }
}
