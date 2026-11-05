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
            @RequestParam(required = false) String locationId,
            @RequestParam(required = false) String goi,
            @RequestParam(required = false) String loaiGoi,
            @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate thamGiaTu,
            @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate thamGiaDen) {
        return ResponseEntity.ok(hoiVienService.list(search, status, locationId,
                new HoiVienService.BoLoc(goi, loaiGoi, thamGiaTu, thamGiaDen), page, pageSize));
    }

    @GetMapping("/{id}")
    public ResponseEntity<HoiVienResponse> getById(@PathVariable Long id) {
        return ResponseEntity.ok(hoiVienService.getById(id));
    }

    /**
     * ĐÃ ĐÓNG — 410 {@code MANUAL_MEMBERSHIP_DISABLED}.
     *
     * <p>Quyết định nghiệp vụ 24/09 và §13.3 của thiết kế: hội viên và gói hội viên CHỈ sinh
     * từ luồng hợp đồng. Giao diện đã gỡ mọi lối vào thủ công, nhưng gỡ nút không đóng được
     * một endpoint — nó vẫn gọi được bằng HTTP, và tiêu chí nghiệm thu §20 dòng 1 nói rõ
     * "không có đường UI HOẶC API".
     *
     * <p>Giữ ánh xạ thay vì xoá hẳn, đúng như thiết kế đề nghị: một client cũ gọi vào đây phải
     * nhận được câu trả lời NÓI RÕ vì sao, không phải 404 khiến người ta đi tìm lỗi định tuyến.
     * Xoá hẳn ở major version tiếp theo.
     *
     * <p>Từ chối TRƯỚC mọi kiểm tra khác — kể cả kiểm quyền. Người có {@code MEMBER_MANAGE}
     * cũng không gọi được: đây không phải chuyện thiếu quyền mà là đường đã đóng.
     */
    @PostMapping
    public ResponseEntity<HoiVienResponse> create(@RequestBody(required = false) Object bo_qua) {
        throw vn.vfl.crm.exception.ProblemException.gone(
                "Tạo hồ sơ hội viên thủ công đã đóng. Hội viên chỉ sinh từ luồng hợp đồng: "
                        + "xác nhận đã thanh toán trên hợp đồng sẽ tự tạo hồ sơ và cấp gói.",
                "MANUAL_MEMBERSHIP_DISABLED");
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
