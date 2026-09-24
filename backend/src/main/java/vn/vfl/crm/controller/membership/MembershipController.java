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
import vn.vfl.crm.service.membership.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/membership-plans")
@RequiredArgsConstructor
public class MembershipController {

    private final MembershipGrantService grantService;
    private final MembershipActivationService activationService;
    private final MembershipFreezeService freezeService;
    private final MembershipPackageService packageService;
    private final vn.vfl.crm.service.membership.renewal.RenewalOrchestrationService renewalService;
    private final MembershipStaffAssignmentService staffAssignmentService;
    private final MembershipManagementQueryService managementQueryService;
    private final UsageAdjustmentService usageAdjustmentService;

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
    @PostMapping("/grant")
    public ResponseEntity<ApiResponse<GrantResponse>> grant(@RequestBody(required = false) Object bo_qua) {
        throw vn.vfl.crm.exception.ProblemException.gone(
                "Cấp gói trực tiếp từ đơn hàng đã đóng. Gói chỉ sinh từ luồng hợp đồng: "
                        + "xác nhận đã thanh toán trên hợp đồng sẽ cấp và kích hoạt gói.",
                "MANUAL_MEMBERSHIP_DISABLED");
    }

    /**
     * @param customerId optional; narrows to the packages one customer holds. Absent keeps the
     *                   whole tenant listing, so callers written before this parameter existed
     *                   behave exactly as they did.
     */
    @GetMapping
    public ResponseEntity<ApiResponse<PageResponse<MembershipResponse>>> list(
            @RequestParam(required = false) Long customerId,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(ApiResponse.ok(
                PageResponse.of(grantService.list(customerId, pageable))));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<MembershipResponse>> getById(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok(grantService.getById(id)));
    }

    /**
     * Read-only eligibility. No side effects: asking never activates.
     */
    @GetMapping("/{id}/eligibility")
    public ResponseEntity<ApiResponse<EligibilityResponse>> eligibility(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok(activationService.checkEligibility(id)));
    }

    @PostMapping("/{id}/activate")
    public ResponseEntity<ApiResponse<MembershipResponse>> activate(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) ActivateRequest req) {
        return ResponseEntity.ok(ApiResponse.ok(activationService.activate(id, req)));
    }

    /**
     * POST /api/v1/membership-plans/{id}/retry-activation
     *
     * <p>Chạy lại việc kích hoạt một gói đã mắc, sau khi ai đó đã sửa nguyên nhân — khai
     * {@code plan_benefits}, cấu hình P02, thu nốt tiền. KHÔNG bỏ qua điều kiện nào: nếu vẫn
     * vướng thì gói vẫn {@code pending}, và {@code activationBlockCode} /
     * {@code activationBlockDetail} / {@code lastActivationAttemptAt} trong kết quả đã là giá
     * trị của lượt thử vừa rồi.
     *
     * <p>Trả 200 kể cả khi vẫn vướng: "vẫn chưa kích hoạt được" là một câu trả lời hợp lệ cho
     * câu hỏi "thử lại xem sao", không phải một lỗi. Màn đọc ba trường trên để biết kết quả.
     *
     * <p>Quyền {@code MEMBERSHIP_ACTIVATION_RETRY} tại CLB bán, tách khỏi
     * {@code MEMBER_MANAGE} và chưa cấp cho vai trò nào (xem {@code V11}).
     */
    @PostMapping("/{id}/retry-activation")
    public ResponseEntity<ApiResponse<MembershipResponse>> retryActivation(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok(activationService.thuKichHoatLai(id)));
    }

    @GetMapping("/{id}/freezes")
    public ResponseEntity<ApiResponse<List<MembershipFreezeResponse>>> listFreezes(
            @PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok(freezeService.list(id)));
    }

    @PostMapping("/{id}/freezes")
    public ResponseEntity<ApiResponse<MembershipFreezeResponse>> freeze(
            @PathVariable Long id, @Valid @RequestBody FreezeRequest req) {
        return ResponseEntity.ok(ApiResponse.ok(freezeService.requestFreeze(id, req)));
    }

    // ═══════════════════════════════════════════════════════════════
    // Package detail and children (BE-07)
    // ═══════════════════════════════════════════════════════════════

    @GetMapping("/{id}/participants")
    public ResponseEntity<ApiResponse<List<ParticipantResponse>>> participants(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok(packageService.listParticipants(id)));
    }

    @GetMapping("/{id}/entitlements")
    public ResponseEntity<ApiResponse<List<EntitlementResponse>>> entitlements(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok(packageService.listEntitlements(id)));
    }

    @GetMapping("/{id}/branch-access")
    public ResponseEntity<ApiResponse<List<String>>> branchAccess(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok(packageService.listBranchAccess(id)));
    }

    /** Ledger history, newest first. Paginated: a long-lived package has unbounded history. */
    @GetMapping("/{id}/usage")
    public ResponseEntity<ApiResponse<PageResponse<UsageLedgerEntryResponse>>> usage(
            @PathVariable Long id,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(ApiResponse.ok(
                PageResponse.of(packageService.listUsageHistory(id, pageable))));
    }

    /**
     * Append a manual usage adjustment. The ledger is append-only — this never edits or
     * removes an existing entry.
     */
    @PostMapping("/{id}/usage-adjustments")
    public ResponseEntity<ApiResponse<UsageLedgerEntryResponse>> adjustUsage(
            @PathVariable Long id,
            @Valid @RequestBody UsageAdjustmentRequest req) {
        return ResponseEntity.ok(ApiResponse.ok(usageAdjustmentService.adjust(id, req)));
    }

    /**
     * Start a renewal of this package (BE-10D).
     *
     * <p>Creates a renewal opportunity and a <strong>draft</strong> order. It confirms no money
     * and grants nothing: the new cycle is granted through {@code /grant} once the order is
     * confirmed. The source package is not extended.
     */
    @PostMapping("/{id}/renewals")
    public ResponseEntity<ApiResponse<RenewalResponse>> renew(
            @PathVariable Long id,
            @Valid @RequestBody RenewalRequest req) {
        return ResponseEntity.ok(ApiResponse.ok(renewalService.initiateRenewal(id, req)));
    }

    // ═══════════════════════════════════════════════════════════════
    // Staff assignment (BE-12)
    // ═══════════════════════════════════════════════════════════════

    @GetMapping("/{id}/staff-assignments")
    public ResponseEntity<ApiResponse<List<StaffAssignmentResponse>>> listAssignments(
            @PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok(staffAssignmentService.list(id)));
    }

    /**
     * Assign a care sale or trainer. Changes only who looks after this package — not the
     * customer owner, the lead owner, the sales attribution, or who taught past sessions.
     */
    @PostMapping("/{id}/staff-assignments")
    public ResponseEntity<ApiResponse<StaffAssignmentResponse>> assignStaff(
            @PathVariable Long id,
            @Valid @RequestBody StaffAssignmentRequest req) {
        return ResponseEntity.ok(ApiResponse.ok(staffAssignmentService.assign(id, req)));
    }

    // ═══════════════════════════════════════════════════════════════
    // Management lists (BE-12) — scoped in the query, count included
    // ═══════════════════════════════════════════════════════════════

    @GetMapping("/unassigned")
    public ResponseEntity<ApiResponse<PageResponse<MembershipResponse>>> unassigned(
            @RequestParam(defaultValue = "care_sale") String role,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(ApiResponse.ok(
                PageResponse.of(managementQueryService.unassigned(role, pageable))));
    }

    @GetMapping("/expiring-soon")
    public ResponseEntity<ApiResponse<PageResponse<MembershipResponse>>> expiringSoon(
            @RequestParam(defaultValue = "30") int withinDays,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(ApiResponse.ok(
                PageResponse.of(managementQueryService.expiringSoon(withinDays, pageable))));
    }
}
