package vn.vfl.crm.service.membership;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.membership.ActivateRequest;
import vn.vfl.crm.dto.membership.EligibilityResponse;
import vn.vfl.crm.dto.membership.MembershipResponse;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.exception.*;
import vn.vfl.crm.repository.MembershipRepository;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.membership.eligibility.ActivationPolicy;
import vn.vfl.crm.service.membership.eligibility.ActivationPolicyProvider;
import vn.vfl.crm.service.membership.eligibility.EligibilityContext;
import vn.vfl.crm.service.membership.eligibility.MembershipEligibilityService;
import vn.vfl.crm.util.VersionCheck;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Activate a pending package (BE-06).
 *
 * <p>Eligibility is not re-derived here — it comes from
 * {@link MembershipEligibilityService}, the same evaluator check-in and booking use, and it
 * is <strong>rechecked inside this transaction</strong>. Whatever a read-only GET said a
 * moment ago is advisory; the decision that counts is the one taken next to the write.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class MembershipActivationService {

    /**
     * Contract code is {@code MEMBERSHIP_ACTIVATE}; unseeded pending P06. {@code MEMBER_MANAGE}
     * is the seeded stand-in, as in BE-03/BE-05. See the BE-06 handoff for the swap.
     */
    private static final String PERM_ACTIVATE = "MEMBER_MANAGE";

    private final MembershipRepository membershipRepository;
    private final MembershipEligibilityService eligibilityService;
    private final ActivationPolicyProvider activationPolicyProvider;
    private final PermissionEvaluator permissionEvaluator;
    private final MembershipDtoMapper mapper;
    private final AuditService auditService;

    // ═══════════════════════════════════════════════════════════════
    // Read-only eligibility
    // ═══════════════════════════════════════════════════════════════

    /**
     * Report whether this package can be activated, and what this caller may do with it.
     * Pure read: no state changes, no ledger rows, no validity extension.
     */
    @Transactional(readOnly = true)
    public EligibilityResponse checkEligibility(Long membershipId) {
        TenantUserPrincipal principal = requirePrincipal();
        Membership membership = load(principal, membershipId);

        var result = eligibilityService.evaluate(
                principal, membership, EligibilityContext.ACTIVATION, null);

        return EligibilityResponse.builder()
                .eligible(result.eligible())
                .conditions(result.conditions())
                .allowedActions(allowedActions(principal, membership, result))
                .build();
    }

    /**
     * What the caller may do, from permissions AND state (membership-decisions.md § 11).
     * Every {@code allowed: false} carries a reason code. The backend rechecks on the command
     * regardless, so this is for hiding buttons, not for authorization.
     */
    private Map<String, EligibilityResponse.ActionAvailability> allowedActions(
            TenantUserPrincipal principal, Membership membership,
            MembershipEligibilityService.EligibilityResult result) {

        Long branchId = sellingBranchId(membership);
        boolean canManage = permissionEvaluator.hasPermission(principal, PERM_ACTIVATE, branchId);
        String status = membership.getStatus();

        return Map.of(
                "activate", availability(
                        canManage && result.eligible(),
                        !canManage ? "NO_PERMISSION"
                                : "active".equals(status) ? "ALREADY_ACTIVE"
                                : result.blockedByPolicy() ? "POLICY_NOT_CONFIGURED"
                                : "NOT_ELIGIBLE"),
                "freeze", availability(canManage && "active".equals(status),
                        !canManage ? "NO_PERMISSION" : "NOT_ACTIVE"),
                "requestExtension", availability(canManage && !"cancelled".equals(status),
                        !canManage ? "NO_PERMISSION" : "CANCELLED"),
                "requestTransfer", availability(canManage && !"cancelled".equals(status),
                        !canManage ? "NO_PERMISSION" : "CANCELLED"),
                "requestUpgrade", availability(canManage && !"cancelled".equals(status),
                        !canManage ? "NO_PERMISSION" : "CANCELLED"),
                "requestCancellation", availability(canManage && !"cancelled".equals(status),
                        !canManage ? "NO_PERMISSION" : "CANCELLED"),
                "requestFreeActivation", availability(canManage && "pending".equals(status),
                        !canManage ? "NO_PERMISSION" : "NOT_PENDING"),
                "adjustUsage", availability(
                        permissionEvaluator.hasPermission(principal, "MEMBERSHIP_USAGE_ADJUST", branchId),
                        "NO_PERMISSION"));
    }

    private static EligibilityResponse.ActionAvailability availability(boolean allowed, String reason) {
        return EligibilityResponse.ActionAvailability.builder()
                .allowed(allowed)
                .reason(allowed ? null : reason)
                .build();
    }

    // ═══════════════════════════════════════════════════════════════
    // Activate
    // ═══════════════════════════════════════════════════════════════

    @Transactional
    public MembershipResponse activate(Long membershipId, ActivateRequest req) {
        TenantUserPrincipal principal = requirePrincipal();
        ActivateRequest command = req != null ? req : new ActivateRequest();

        Membership membership = load(principal, membershipId);
        permissionEvaluator.requirePermission(principal, PERM_ACTIVATE, sellingBranchId(membership));

        // Idempotent replay: already active means the work is done. Returning early here is
        // what keeps a repeated call from adding the duration a second time.
        if ("active".equals(membership.getStatus())) {
            log.debug("Activation replay for membership {}: already active", membershipId);
            return mapper.toResponse(membership);
        }

        // The client's own last-read value; never now().
        VersionCheck.assertNotStale(membership.getUpdatedAt(), command.getExpectedVersion());

        String vuong = kichHoat(principal, membership, command);
        if (vuong != null) {
            /* Đường NGƯỜI DÙNG bấm: chưa đủ điều kiện thì ném lỗi, vì người bấm cần biết ngay
               vì sao. Đường tự động sau khi xác nhận tiền thì KHÔNG ném — xem kichHoatSauThanhToan. */
            throw new PolicyViolationException(
                    vuong.startsWith(POLICY_CHUA_CAU_HINH) ? "POLICY_NOT_CONFIGURED" : "NOT_READY",
                    vuong);
        }
        return mapper.toResponse(membership);
    }

    static final String POLICY_CHUA_CAU_HINH = "Chưa kích hoạt được: chính sách P02";

    /**
     * Kích hoạt gói ngay sau khi hợp đồng đã thu đủ — KHÔNG kiểm quyền của người thao tác.
     *
     * <h3>Vì sao không kiểm quyền ở đây</h3>
     *
     * Từ quyết định nghiệp vụ 24/09, kích hoạt là HỆ QUẢ của việc xác nhận đã thu đủ tiền, không
     * phải một quyết định riêng của con người. Người xác nhận tiền có {@code PAYMENT_CONFIRM};
     * đòi thêm {@code MEMBER_MANAGE} sẽ biến "bấm một nút" thành "bấm một nút rồi đi tìm người
     * khác bấm nút thứ hai" — đúng cái đang phải sửa.
     *
     * <p>Thẩm quyền của lệnh này là {@code PAYMENT_CONFIRM} đã được kiểm ở
     * {@code ContractPaymentConfirmationService}. Điều kiện P02 vẫn được kiểm đầy đủ; chỉ phần
     * "ai được bấm" là do lệnh gọi quyết định.
     *
     * @return {@code null} khi đã kích hoạt xong; ngược lại là lý do chưa kích hoạt được
     */
    @Transactional
    public String kichHoatSauThanhToan(TenantUserPrincipal principal, Membership membership) {
        if ("active".equals(membership.getStatus())) return null;
        return kichHoat(principal, membership, new ActivateRequest());
    }

    /**
     * Phần lõi dùng chung: kiểm điều kiện rồi ghi. Trả lý do thay vì ném, để bên gọi tự chọn
     * cách phản ứng — người bấm nút thì cần lỗi, còn luồng tự động thì cần giữ tiền đã ghi
     * nhận và báo lại vì sao gói chưa sống.
     */
    private String kichHoat(TenantUserPrincipal principal, Membership membership,
                            ActivateRequest command) {
        // Recheck next to the write, not from whatever the GET reported earlier.
        var result = eligibilityService.evaluate(
                principal, membership, EligibilityContext.ACTIVATION, null);

        if (!result.eligible()) {
            List<String> failed = result.failedCodes();
            if (result.blockedByPolicy()) {
                return POLICY_CHUA_CAU_HINH + " chưa được duyệt/cấu hình. "
                        + "Điều kiện chưa xác định: " + String.join(", ", failed);
            }
            return "Chưa đủ điều kiện kích hoạt: " + String.join(", ", failed);
        }

        var policyOpt = activationPolicyProvider.forTenant(principal.getActiveTenantId());
        if (policyOpt.isEmpty()) {
            return POLICY_CHUA_CAU_HINH + " chưa được cấu hình.";
        }
        ActivationPolicy policy = policyOpt.get();

        OffsetDateTime validFrom = resolveStart(policy, command);
        OffsetDateTime validUntil = computeValidUntil(membership, validFrom);

        membership.setStatus("active");
        membership.setActivatedAt(OffsetDateTime.now());
        membership.setValidFrom(validFrom);
        membership.setValidUntil(validUntil);
        membershipRepository.save(membership);

        auditService.log("Membership", membership.getId(), "ACTIVATE", "pending",
                Map.of("status", "active",
                        "validFrom", String.valueOf(validFrom),
                        "validUntil", String.valueOf(validUntil),
                        "idempotencyKey", String.valueOf(command.getIdempotencyKey())),
                sellingBranchId(membership));
        return null;
    }

    /**
     * Where the validity window opens. A future start is allowed only when policy says so —
     * otherwise a supplied date is a field error rather than being quietly dropped.
     */
    private OffsetDateTime resolveStart(ActivationPolicy policy, ActivateRequest command) {
        if (policy.startDateRule() == ActivationPolicy.StartDateRule.REQUESTED_DATE) {
            return command.getRequestedStartAt() != null
                    ? command.getRequestedStartAt()
                    : OffsetDateTime.now();
        }
        if (command.getRequestedStartAt() != null) {
            throw new FieldValidationException("requestedStartAt",
                    "Chính sách hiện tại tính hiệu lực từ thời điểm kích hoạt, không nhận ngày chỉ định");
        }
        return OffsetDateTime.now();
    }

    /**
     * End of the validity window, exclusive: the package is usable up to but not including
     * {@code validUntil} ({@code [validFrom, validUntil)}).
     *
     * <p>Duration comes from the product version as sold, plus the bonus months/days on the
     * order line. A plan with no duration at all is refused rather than producing a window of
     * zero length, which would be a package that expires the moment it opens.
     */
    private OffsetDateTime computeValidUntil(Membership membership, OffsetDateTime validFrom) {
        OrderItem orderItem = membership.getOrderItem();
        if (orderItem == null || orderItem.getProductVersion() == null) {
            throw new StateConflictException("PRODUCT_VERSION_MISSING",
                    "Gói không đọc được phiên bản sản phẩm nên không tính được hạn dùng");
        }
        ProductVersion pv = orderItem.getProductVersion();

        int months = pv.getDurationMonths() != null ? pv.getDurationMonths() : 0;
        int days = pv.getDurationDays() != null ? pv.getDurationDays() : 0;
        int bonusMonths = orderItem.getBonusMonths() != null ? orderItem.getBonusMonths() : 0;
        int bonusDays = orderItem.getBonusDays() != null ? orderItem.getBonusDays() : 0;

        if (months + days + bonusMonths + bonusDays <= 0) {
            throw new FieldValidationException("durationMonths",
                    "Thời hạn gói không xác định (0 tháng, 0 ngày) nên không tính được hạn dùng");
        }

        return validFrom.plusMonths(months).plusDays(days)
                .plusMonths(bonusMonths).plusDays(bonusDays);
    }

    // ═══════════════════════════════════════════════════════════════
    // Internal
    // ═══════════════════════════════════════════════════════════════

    private Membership load(TenantUserPrincipal principal, Long membershipId) {
        return membershipRepository
                .findByTenantIdAndId(principal.getActiveTenantId(), membershipId)
                .orElseThrow(() -> new ResourceNotFoundException("Membership", membershipId));
    }

    private static Long sellingBranchId(Membership membership) {
        return Optional.ofNullable(membership.getOrderItem())
                .map(OrderItem::getOrder)
                .map(order -> order.getBranch() != null ? order.getBranch().getId() : null)
                .orElse(null);
    }

    private static TenantUserPrincipal requirePrincipal() {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        if (principal == null) {
            throw new IllegalStateException("No authenticated principal in context");
        }
        return principal;
    }
}
