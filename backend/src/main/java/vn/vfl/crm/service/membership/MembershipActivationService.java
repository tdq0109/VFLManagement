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
import vn.vfl.crm.service.membership.eligibility.ConditionCode;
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

    /**
     * Quyền thử lại, tách khỏi quyền kích hoạt.
     *
     * <p>Mã này CÓ trong danh mục (V11) và KHÔNG được cấp cho vai trò nào — cấp là quyết định
     * của chủ dự án, chạy qua {@code tools/grant_activation_retry.sql}. Chưa cấp thì nút thử
     * lại trả 403, và đó là hành vi đúng: một nút chạy lại việc kích hoạt hàng loạt gói đã mắc
     * không nên tự mở cho mọi người bán.
     */
    private static final String PERM_RETRY = "MEMBERSHIP_ACTIVATION_RETRY";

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
     * Thử kích hoạt lại một gói đã mắc, sau khi ai đó đã sửa nguyên nhân.
     *
     * <h3>Khác {@link #activate} ở đâu</h3>
     *
     * Không khác ở điều kiện — KHÔNG bỏ qua phép kiểm nào. Khác ở hai chỗ:
     *
     * <ul>
     *   <li><strong>Quyền riêng.</strong> {@code MEMBERSHIP_ACTIVATION_RETRY} chứ không phải
     *       {@code MEMBER_MANAGE}. Người sửa được danh mục và chính sách là một nhóm hẹp hơn
     *       người bán hàng, và việc thử lại thường đi liền với việc sửa đó.</li>
     *   <li><strong>Trả lại lý do thay vì ném.</strong> Thử lại mà vẫn vướng là một câu trả lời
     *       hợp lệ, không phải một lỗi: người bấm muốn biết "vẫn còn vướng gì", và sau lượt này
     *       thì {@code activationBlockCode} trên gói đã là giá trị mới.</li>
     * </ul>
     *
     * <p>Gói đã {@code active} thì trả về luôn — bấm lại không cộng thêm thời hạn lần nữa.
     */
    @Transactional
    public MembershipResponse thuKichHoatLai(Long membershipId) {
        TenantUserPrincipal principal = requirePrincipal();
        Membership membership = load(principal, membershipId);
        permissionEvaluator.requirePermission(principal, PERM_RETRY, sellingBranchId(membership));

        if ("active".equals(membership.getStatus())) {
            return mapper.toResponse(membership);
        }

        String vuong = kichHoat(principal, membership, new ActivateRequest());
        if (vuong != null) {
            log.info("Thử kích hoạt lại gói {} vẫn vướng: {}", membershipId, vuong);
        }
        /* Trả về bản ghi đã cập nhật dù thành công hay không: màn đọc `activationBlockCode`,
           `activationBlockDetail` và `lastActivationAttemptAt` từ chính đối tượng này, nên nó
           vẽ lại được ngay mà không cần một lượt GET nữa. */
        return mapper.toResponse(membership);
    }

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
        /* Mọi lối ra của phương thức này đều phải để lại dấu vết trên chính gói.

           Trước thay đổi này, lý do chỉ đi về trong kết quả của lời gọi và biến mất cùng cái
           toast. Người mở lại màn Hội viên hôm sau thấy "Chờ kích hoạt" và không có cách nào
           biết vướng gì, đã thử chưa, hay thử lúc nào — ba câu hỏi đầu tiên của người vận
           hành. Ghi ngay ở đây, không phải ở bên gọi, vì bên gọi có hai (lệnh xác nhận tiền và
           nút thử lại) và chúng sẽ trôi khỏi nhau. */
        membership.setLastActivationAttemptAt(OffsetDateTime.now());

        // Recheck next to the write, not from whatever the GET reported earlier.
        var result = eligibilityService.evaluate(
                principal, membership, EligibilityContext.ACTIVATION, null);

        if (!result.eligible()) {
            List<String> failed = result.failedCodes();
            if (result.blockedByPolicy()) {
                return ghiVuongMac(membership, ConditionCode.POLICY_NOT_CONFIGURED,
                        POLICY_CHUA_CAU_HINH + " chưa được duyệt/cấu hình. "
                                + "Điều kiện chưa xác định: " + String.join(", ", failed));
            }
            /* Mã ghi lại là điều kiện hỏng ĐẦU TIÊN, còn chi tiết liệt kê tất cả. FE cần một
               giá trị để rẽ nhánh, người vận hành cần trọn danh sách để sửa một lượt. */
            String ma = failed.isEmpty() ? "NOT_READY" : failed.get(0);
            return ghiVuongMac(membership, ma,
                    "Chưa đủ điều kiện kích hoạt: " + String.join(", ", failed));
        }

        var policyOpt = activationPolicyProvider.forTenant(principal.getActiveTenantId());
        if (policyOpt.isEmpty()) {
            return ghiVuongMac(membership, ConditionCode.POLICY_NOT_CONFIGURED,
                    POLICY_CHUA_CAU_HINH + " chưa được cấu hình.");
        }
        ActivationPolicy policy = policyOpt.get();

        OffsetDateTime validFrom = resolveStart(policy, command);
        OffsetDateTime validUntil = computeValidUntil(membership, validFrom);

        membership.setStatus("active");
        membership.setActivatedAt(OffsetDateTime.now());
        membership.setValidFrom(validFrom);
        membership.setValidUntil(validUntil);
        // Kích hoạt được rồi thì xoá vướng mắc cũ: để lại sẽ thành một lời tố cáo sai về một
        // gói đang sống bình thường.
        membership.setActivationBlockCode(null);
        membership.setActivationBlockDetail(null);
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
     * Ghi vướng mắc lên gói và trả lại chính câu đó cho bên gọi.
     *
     * <p>Lưu ngay chứ không chờ transaction flush: đường tự động sau khi thu tiền KHÔNG ném
     * ngoại lệ (tiền phải giữ), nên nếu không lưu ở đây thì trạng thái vướng mắc phụ thuộc vào
     * việc entity có còn được quản lý hay không — thứ thay đổi theo bên gọi.
     */
    private String ghiVuongMac(Membership membership, String ma, String chiTiet) {
        membership.setActivationBlockCode(ma);
        membership.setActivationBlockDetail(chiTiet);
        membershipRepository.save(membership);
        return chiTiet;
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
