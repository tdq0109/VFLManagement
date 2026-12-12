package vn.vfl.crm.service.membership.eligibility;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.dto.membership.EligibilityResponse;
import vn.vfl.crm.entity.customer.Member;
import vn.vfl.crm.entity.membership.*;
import vn.vfl.crm.entity.sales.Contract;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.sales.PaymentAllocation;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * The one place that decides whether a package may be used or activated (BE-06).
 *
 * <p>Activation (HV06), check-in (HV11), booking, freeze (HV08) and change-request apply
 * (HV10) all ask this service instead of each re-deriving the formula. The question differs
 * by {@link EligibilityContext}; the answer is always the same shape — a list of named
 * conditions, each met or not — so a refusal can always say why.
 *
 * <h2>Rules that hold in every context</h2>
 * <ul>
 *   <li><strong>Read-only.</strong> Evaluating never writes. {@code @Transactional(readOnly)}.</li>
 *   <li><strong>Sold snapshots, not current product policy.</strong> Thresholds come from
 *       {@code memberships.*_snapshot}. Re-pricing a product must not change what an
 *       already-sold package requires.</li>
 *   <li><strong>Unconfigured policy is never "allowed".</strong> A condition whose policy is
 *       open is reported {@code met = false, policyBlocked = true}.</li>
 *   <li><strong>Active is not enough.</strong> Usage additionally checks participant, branch,
 *       freeze, validity window and quota.</li>
 *   <li><strong>Amounts are masked</strong> without finance-read permission.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class MembershipEligibilityService {

    /**
     * Contract code for seeing money. Not seeded — policy P07's registered default is
     * "deny finance", so until it is granted every caller sees ratios described in words
     * rather than amounts. That default is the approved behaviour, not a workaround.
     */
    public static final String PERM_FINANCE_READ = "MEMBER_FINANCE_READ";

    private final PaymentAllocationRepository paymentAllocationRepository;
    private final ContractRepository contractRepository;
    private final MemberRepository memberRepository;
    private final MembershipParticipantRepository participantRepository;
    private final MembershipBranchAccessRepository branchAccessRepository;
    private final MembershipFreezeRepository freezeRepository;
    private final MembershipEntitlementRepository entitlementRepository;
    private final UsageLedgerRepository usageLedgerRepository;
    private final ActivationPolicyProvider activationPolicyProvider;
    private final PermissionEvaluator permissionEvaluator;

    // ═══════════════════════════════════════════════════════════════
    // Entry points
    // ═══════════════════════════════════════════════════════════════

    /**
     * Evaluate a package for an operation.
     *
     * @param usage extra facts the usage contexts need (who, where, which entitlement);
     *              ignored for {@link EligibilityContext#ACTIVATION} and may be null
     */
    @Transactional(readOnly = true)
    public EligibilityResult evaluate(TenantUserPrincipal principal, Membership membership,
                                      EligibilityContext context, UsageRequest usage) {
        Long tenantId = principal.getActiveTenantId();
        boolean showMoney = canReadFinance(principal, membership);
        List<EligibilityResponse.Condition> conditions = new ArrayList<>();

        if (context == EligibilityContext.ACTIVATION) {
            evaluateActivation(tenantId, membership, showMoney, conditions);
        } else {
            evaluateUsage(tenantId, membership, usage, conditions);
        }

        // Shared: the member profile behind the package must not be blocked or archived.
        conditions.add(memberActiveCondition(tenantId, membership));

        boolean eligible = conditions.stream().allMatch(EligibilityResponse.Condition::isMet);
        return new EligibilityResult(eligible, List.copyOf(conditions));
    }

    // ═══════════════════════════════════════════════════════════════
    // Activation conditions
    // ═══════════════════════════════════════════════════════════════

    private void evaluateActivation(Long tenantId, Membership membership, boolean showMoney,
                                    List<EligibilityResponse.Condition> conditions) {
        // 1. State
        conditions.add(condition(ConditionCode.PACKAGE_STATUS,
                "pending".equals(membership.getStatus()),
                "pending".equals(membership.getStatus())
                        ? "Gói đang chờ kích hoạt"
                        : "Chỉ kích hoạt gói ở trạng thái pending. Hiện tại: " + membership.getStatus()));

        // 2. Duration must be usable, or validUntil cannot be computed.
        conditions.add(durationCondition(membership));

        // 2b. A package with no entitlement grants nothing once it is live.
        conditions.add(benefitsReadyCondition(tenantId, membership));

        OrderItem orderItem = membership.getOrderItem();

        // 3. A zero-price package must not be activated through this path at all.
        conditions.add(freeApprovalCondition(orderItem));

        Optional<ActivationPolicy> policy = activationPolicyProvider.forTenant(tenantId);

        // 4. Payment ratio. The required ratio is the SOLD snapshot unless policy overrides.
        conditions.add(paymentRatioCondition(tenantId, membership, orderItem, policy, showMoney));

        // 5..7 need P02 to say whether they apply at all.
        if (policy.isEmpty()) {
            conditions.add(policyBlocked(ConditionCode.CONTRACT_SIGNED,
                    "Chưa cấu hình chính sách P02: chưa biết có bắt buộc hợp đồng đã ký hay không"));
            conditions.add(policyBlocked(ConditionCode.NO_DEBT_BLOCK,
                    "Chưa cấu hình chính sách P02: chưa biết mức nợ nào chặn kích hoạt"));
            conditions.add(policyBlocked(ConditionCode.START_DATE,
                    "Chưa cấu hình chính sách P02: chưa biết ngày hiệu lực tính từ đâu"));
            return;
        }

        ActivationPolicy resolved = policy.get();

        if (resolved.contractRequired()) {
            boolean signed = hasSignedContract(tenantId, orderItem);
            conditions.add(condition(ConditionCode.CONTRACT_SIGNED, signed,
                    signed ? "Hợp đồng đã được ký" : "Chưa có hợp đồng được ký"));
        } else {
            conditions.add(condition(ConditionCode.CONTRACT_SIGNED, true,
                    "Chính sách không yêu cầu hợp đồng ký trước khi kích hoạt"));
        }

        if (resolved.debtBlocksActivation()) {
            boolean clear = !hasOverdueDebt(tenantId, orderItem);
            conditions.add(condition(ConditionCode.NO_DEBT_BLOCK, clear,
                    clear ? "Không có khoản nợ quá hạn"
                          : "Còn khoản đến hạn chưa thu đủ"));
        } else {
            conditions.add(condition(ConditionCode.NO_DEBT_BLOCK, true,
                    "Chính sách không chặn kích hoạt vì công nợ"));
        }

        conditions.add(condition(ConditionCode.START_DATE, true,
                resolved.startDateRule() == ActivationPolicy.StartDateRule.REQUESTED_DATE
                        ? "Ngày hiệu lực theo ngày được chỉ định"
                        : "Ngày hiệu lực tính từ thời điểm kích hoạt"));
    }

    /**
     * Gói phải có ít nhất một quyền lợi trước khi được cho sống.
     *
     * <h2>Vì sao là điều kiện chặn, không phải cảnh báo</h2>
     *
     * Kích hoạt một gói 0 quyền lợi cho ra một hợp đồng <em>trông như</em> đã hoàn tất: hợp
     * đồng {@code completed}, gói {@code active}, tiền đã thu đủ — và khách đến cửa thì mọi
     * phép kiểm sử dụng dừng ở {@code QUOTA_AVAILABLE} với "Không tìm thấy quyền lợi". Sai sót
     * lộ ra ở quầy lễ tân chứ không ở chỗ gây ra nó.
     *
     * <p>Chặn ở đây thì hợp đồng dừng lại ở {@code signed}/"Chờ kích hoạt" với lý do đọc được,
     * tiền không bị hoàn, và người khai danh mục có chỗ để sửa rồi thử lại (HV — retry).
     *
     * <h2>Nguyên nhân gốc nằm ở danh mục</h2>
     *
     * Entitlement được chụp từ {@code plan_benefits} lúc cấp gói. Rỗng ở đây nghĩa là phiên bản
     * sản phẩm rỗng lúc bán — thứ mà {@code ProductReadinessService} chặn ở đầu luồng. Điều
     * kiện này là lưới thứ hai, cho những gói đã bán trước khi lưới thứ nhất có mặt.
     */
    private EligibilityResponse.Condition benefitsReadyCondition(Long tenantId,
                                                                 Membership membership) {
        int soQuyenLoi = entitlementRepository
                .countByTenantIdAndMembershipId(tenantId, membership.getId());
        return condition(ConditionCode.BENEFITS_READY, soQuyenLoi > 0,
                soQuyenLoi > 0
                        ? "Gói có " + soQuyenLoi + " quyền lợi"
                        : "Gói chưa có quyền lợi nào. Phiên bản sản phẩm chưa khai plan_benefits "
                          + "nên gói cấp ra không cho sử dụng dịch vụ nào.");
    }

    /**
     * Duration must produce a real window. A plan with no months and no days would give
     * {@code validUntil == validFrom}, i.e. a package that is expired the instant it opens,
     * because the interval is half-open {@code [validFrom, validUntil)}.
     */
    private EligibilityResponse.Condition durationCondition(Membership membership) {
        OrderItem orderItem = membership.getOrderItem();
        if (orderItem == null || orderItem.getProductVersion() == null) {
            return condition(ConditionCode.DURATION_DEFINED, false,
                    "Không đọc được phiên bản sản phẩm của gói");
        }
        boolean usable = vn.vfl.crm.service.membership.HanDungGoi.cuaDong(orderItem).coThoiHan();
        boolean pt = vn.vfl.crm.service.membership.HanDungGoi.laGoiPt(orderItem.getProductVersion());
        return condition(ConditionCode.DURATION_DEFINED, usable,
                usable ? "Thời hạn gói hợp lệ"
                       : pt ? "Gói PT chưa khai số buổi nên không tính được hạn dùng (mỗi buổi 4 ngày) — "
                              + "khai số buổi ở màn Sản phẩm"
                            : "Thời hạn gói không xác định (0 tháng, 0 ngày) nên không tính được hạn dùng");
    }

    /**
     * A free package must go through the approved free-activation request (HV10), where it is
     * reviewed. Activating it directly would be a way to hand out a package for nothing with
     * no approval trail, so the condition fails rather than passes.
     */
    private EligibilityResponse.Condition freeApprovalCondition(OrderItem orderItem) {
        if (orderItem == null) {
            return condition(ConditionCode.FREE_APPROVAL, false, "Không đọc được dòng đơn của gói");
        }
        BigDecimal net = orderItem.getNetAmount();
        boolean isFree = Boolean.TRUE.equals(orderItem.getIsGift())
                || (net != null && net.compareTo(BigDecimal.ZERO) == 0);
        if (!isFree) {
            return condition(ConditionCode.FREE_APPROVAL, true, "Không yêu cầu duyệt miễn phí");
        }
        return condition(ConditionCode.FREE_APPROVAL, false,
                "Gói miễn phí phải đi qua yêu cầu free_activation đã duyệt, không kích hoạt trực tiếp");
    }

    /**
     * Collected ÷ sold for this order item, counting only allocations of <strong>confirmed
     * receipt</strong> payments. Pending or failed payments, and refunds, do not count toward
     * the threshold.
     */
    private EligibilityResponse.Condition paymentRatioCondition(
            Long tenantId, Membership membership, OrderItem orderItem,
            Optional<ActivationPolicy> policy, boolean showMoney) {

        if (orderItem == null || orderItem.getNetAmount() == null) {
            return condition(ConditionCode.PAYMENT_RATIO, false, "Không đọc được giá trị dòng đơn");
        }

        // The threshold as SOLD. A later price or policy change must not move it.
        BigDecimal required = policy.map(ActivationPolicy::minPaymentRatio)
                .orElse(membership.getActivationPaymentRatioSnapshot());
        if (required == null) {
            required = membership.getActivationPaymentRatioSnapshot();
        }
        if (required == null) {
            return policyBlocked(ConditionCode.PAYMENT_RATIO,
                    "Chưa có ngưỡng thanh toán trong snapshot của gói");
        }

        BigDecimal soldGross = orderItem.getGrossAmount() != null
                ? orderItem.getGrossAmount() : orderItem.getNetAmount();
        BigDecimal collected = collectedFor(tenantId, orderItem.getId());

        if (soldGross.compareTo(BigDecimal.ZERO) <= 0) {
            // Nothing to collect; the free-activation condition governs this case instead.
            return condition(ConditionCode.PAYMENT_RATIO, true, "Dòng đơn không có giá trị phải thu");
        }

        // S-15: a minimum amount sold with the package replaces the ratio, unless the tenant policy sets a ratio.
        BigDecimal minAmount = policy.map(ActivationPolicy::minPaymentRatio).isPresent()
                ? null : membership.getActivationMinAmountSnapshot();
        if (minAmount != null) {
            int quantity = orderItem.getQuantity() == null ? 1 : orderItem.getQuantity();
            BigDecimal requiredAmount = minAmount.multiply(BigDecimal.valueOf(quantity)).min(soldGross);
            boolean metAmount = collected.compareTo(requiredAmount) >= 0;
            String amountDetail = showMoney
                    ? "Đã thu %s/%s (yêu cầu tối thiểu %s)".formatted(
                            collected.toPlainString(), soldGross.toPlainString(), requiredAmount.toPlainString())
                    : metAmount ? "Đã đạt ngưỡng thanh toán để kích hoạt"
                                : "Chưa đạt ngưỡng thanh toán để kích hoạt";
            return condition(ConditionCode.PAYMENT_RATIO, metAmount, amountDetail);
        }

        BigDecimal ratio = collected.divide(soldGross, 6, RoundingMode.HALF_UP);
        boolean met = ratio.compareTo(required) >= 0;

        String detail;
        if (showMoney) {
            detail = "Đã thu %s/%s (%s%%, yêu cầu %s%%)".formatted(
                    soldGross.toPlainString().isEmpty() ? "0" : collected.toPlainString(),
                    soldGross.toPlainString(),
                    percent(ratio), percent(required));
        } else {
            // No finance permission: say whether the bar is cleared, never how much money moved.
            detail = met ? "Đã đạt ngưỡng thanh toán để kích hoạt"
                         : "Chưa đạt ngưỡng thanh toán để kích hoạt";
        }
        return condition(ConditionCode.PAYMENT_RATIO, met, detail);
    }

    private BigDecimal collectedFor(Long tenantId, Long orderItemId) {
        List<PaymentAllocation> allocations =
                paymentAllocationRepository.findConfirmedReceiptAllocations(tenantId, orderItemId);
        BigDecimal total = BigDecimal.ZERO;
        for (PaymentAllocation allocation : allocations) {
            if (allocation.getGrossAmount() != null) {
                total = total.add(allocation.getGrossAmount());
            }
        }
        return total;
    }

    private boolean hasSignedContract(Long tenantId, OrderItem orderItem) {
        if (orderItem == null || orderItem.getOrder() == null) {
            return false;
        }
        return contractRepository
                .existsByTenantIdAndOrderIdAndStatus(tenantId, orderItem.getOrder().getId(), "signed");
    }

    private boolean hasOverdueDebt(Long tenantId, OrderItem orderItem) {
        if (orderItem == null || orderItem.getOrder() == null) {
            return false;
        }
        return paymentAllocationRepository
                .countOverdueInstallments(tenantId, orderItem.getOrder().getId(), OffsetDateTime.now()) > 0;
    }

    // ═══════════════════════════════════════════════════════════════
    // Usage conditions (access / booking)
    // ═══════════════════════════════════════════════════════════════

    /**
     * Facts a usage check needs beyond the package itself.
     *
     * @param participantId who is trying to use it
     * @param branchId      where
     * @param entitlementId which benefit is being drawn on; null skips the quota condition
     * @param at            the moment being tested
     */
    public record UsageRequest(Long participantId, Long branchId, Long entitlementId, OffsetDateTime at) {}

    private void evaluateUsage(Long tenantId, Membership membership, UsageRequest usage,
                               List<EligibilityResponse.Condition> conditions) {
        OffsetDateTime at = (usage != null && usage.at() != null) ? usage.at() : OffsetDateTime.now();

        // Being active is the start of the question, not the end of it.
        boolean active = "active".equals(membership.getStatus());
        conditions.add(condition(ConditionCode.PACKAGE_ACTIVE, active,
                active ? "Gói đang hoạt động" : "Gói không ở trạng thái active: " + membership.getStatus()));

        conditions.add(validityCondition(membership, at));
        conditions.add(participantCondition(tenantId, membership, usage, at));
        conditions.add(branchCondition(tenantId, membership, usage));
        conditions.add(freezeCondition(tenantId, membership, at));
        conditions.add(quotaCondition(tenantId, usage));

        // Debt tolerance for USAGE belongs to P08, which is open.
        conditions.add(policyBlocked(ConditionCode.NO_DEBT_BLOCK,
                "Chưa cấu hình chính sách P08: chưa biết công nợ có chặn sử dụng hay không"));
    }

    /**
     * Half-open interval {@code [validFrom, validUntil)}: valid at exactly {@code validFrom},
     * expired at exactly {@code validUntil}. Comparison is instant-based, so a package sold in
     * one timezone and used in another is judged on the same moment in time.
     */
    private EligibilityResponse.Condition validityCondition(Membership membership, OffsetDateTime at) {
        OffsetDateTime from = membership.getValidFrom();
        OffsetDateTime until = membership.getValidUntil();
        if (from == null || until == null) {
            return condition(ConditionCode.WITHIN_VALIDITY, false,
                    "Gói chưa có khoảng hiệu lực");
        }
        if (at.isBefore(from)) {
            return condition(ConditionCode.WITHIN_VALIDITY, false, "Gói chưa đến ngày hiệu lực");
        }
        if (!at.isBefore(until)) {
            return condition(ConditionCode.WITHIN_VALIDITY, false, "Gói đã hết hạn");
        }
        return condition(ConditionCode.WITHIN_VALIDITY, true, "Trong thời hạn sử dụng");
    }

    private EligibilityResponse.Condition participantCondition(
            Long tenantId, Membership membership, UsageRequest usage, OffsetDateTime at) {
        if (usage == null || usage.participantId() == null) {
            return condition(ConditionCode.PARTICIPANT_VALID, false,
                    "Chưa xác định người sử dụng");
        }
        List<MembershipParticipant> participants =
                participantRepository.findByTenantIdAndMembershipId(tenantId, membership.getId());
        for (MembershipParticipant participant : participants) {
            if (!participant.getId().equals(usage.participantId())) {
                continue;
            }
            boolean started = participant.getValidFrom() == null || !at.isBefore(participant.getValidFrom());
            boolean notEnded = participant.getValidUntil() == null || at.isBefore(participant.getValidUntil());
            return condition(ConditionCode.PARTICIPANT_VALID, started && notEnded,
                    started && notEnded ? "Người sử dụng hợp lệ"
                            : "Quyền sử dụng của người này không còn hiệu lực");
        }
        return condition(ConditionCode.PARTICIPANT_VALID, false,
                "Người này không thuộc gói");
    }

    private EligibilityResponse.Condition branchCondition(
            Long tenantId, Membership membership, UsageRequest usage) {
        if (usage == null || usage.branchId() == null) {
            return condition(ConditionCode.BRANCH_ALLOWED, false, "Chưa xác định chi nhánh sử dụng");
        }
        List<MembershipBranchAccess> allowed =
                branchAccessRepository.findByTenantIdAndMembershipId(tenantId, membership.getId());
        boolean ok = allowed.stream()
                .anyMatch(a -> a.getBranch() != null && a.getBranch().getId().equals(usage.branchId()));
        return condition(ConditionCode.BRANCH_ALLOWED, ok,
                ok ? "Gói được dùng tại chi nhánh này"
                   : "Gói không bao gồm quyền sử dụng tại chi nhánh này");
    }

    private EligibilityResponse.Condition freezeCondition(
            Long tenantId, Membership membership, OffsetDateTime at) {
        List<MembershipFreeze> freezes =
                freezeRepository.findByTenantIdAndMembershipId(tenantId, membership.getId());
        for (MembershipFreeze freeze : freezes) {
            boolean effective = "approved".equals(freeze.getStatus());
            if (!effective) {
                continue;
            }
            boolean covers = freeze.getStartsAt() != null && freeze.getEndsAt() != null
                    && !at.isBefore(freeze.getStartsAt()) && at.isBefore(freeze.getEndsAt());
            if (covers) {
                return condition(ConditionCode.NOT_FROZEN, false, "Gói đang trong thời gian bảo lưu");
            }
        }
        return condition(ConditionCode.NOT_FROZEN, true, "Gói không trong thời gian bảo lưu");
    }

    private EligibilityResponse.Condition quotaCondition(Long tenantId, UsageRequest usage) {
        if (usage == null || usage.entitlementId() == null) {
            return condition(ConditionCode.QUOTA_AVAILABLE, true,
                    "Không xét hạn mức cho thao tác này");
        }
        Optional<MembershipEntitlement> entitlement =
                entitlementRepository.findById(usage.entitlementId())
                        .filter(e -> e.getTenant().getId().equals(tenantId));
        if (entitlement.isEmpty()) {
            return condition(ConditionCode.QUOTA_AVAILABLE, false, "Không tìm thấy quyền lợi");
        }
        if (Boolean.TRUE.equals(entitlement.get().getIsUnlimited())) {
            return condition(ConditionCode.QUOTA_AVAILABLE, true, "Quyền lợi không giới hạn");
        }
        int balance = usageLedgerRepository.balanceForEntitlement(tenantId, usage.entitlementId());
        int perUse = entitlement.get().getUnitsPerUse() != null ? entitlement.get().getUnitsPerUse() : 1;
        boolean enough = balance >= perUse;
        return condition(ConditionCode.QUOTA_AVAILABLE, enough,
                enough ? "Còn đủ lượt sử dụng" : "Không còn đủ lượt sử dụng");
    }

    // ═══════════════════════════════════════════════════════════════
    // Shared
    // ═══════════════════════════════════════════════════════════════

    private EligibilityResponse.Condition memberActiveCondition(Long tenantId, Membership membership) {
        OrderItem orderItem = membership.getOrderItem();
        if (orderItem == null || orderItem.getOrder() == null
                || orderItem.getOrder().getCustomer() == null) {
            return condition(ConditionCode.MEMBER_ACTIVE, true,
                    "Không gắn với hồ sơ hội viên cụ thể");
        }
        Long customerId = orderItem.getOrder().getCustomer().getId();
        Optional<Member> member = memberRepository.findByTenantIdAndCustomerId(tenantId, customerId);
        if (member.isEmpty()) {
            return condition(ConditionCode.MEMBER_ACTIVE, true, "Chưa có hồ sơ hội viên");
        }
        boolean active = "active".equals(member.get().getStatus());
        return condition(ConditionCode.MEMBER_ACTIVE, active,
                active ? "Hồ sơ hội viên đang hoạt động"
                       : "Hồ sơ hội viên đang ở trạng thái " + member.get().getStatus());
    }

    /**
     * Whether this caller may see amounts. Checked at the selling branch of the package, so a
     * finance grant at one club does not reveal another club's numbers.
     */
    private boolean canReadFinance(TenantUserPrincipal principal, Membership membership) {
        Long branchId = null;
        if (membership.getOrderItem() != null && membership.getOrderItem().getOrder() != null
                && membership.getOrderItem().getOrder().getBranch() != null) {
            branchId = membership.getOrderItem().getOrder().getBranch().getId();
        }
        return permissionEvaluator.hasPermission(principal, PERM_FINANCE_READ, branchId);
    }

    private static String percent(BigDecimal ratio) {
        return ratio.multiply(BigDecimal.valueOf(100))
                .setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private static EligibilityResponse.Condition condition(String code, boolean met, String detail) {
        return EligibilityResponse.Condition.builder().code(code).met(met).detail(detail).build();
    }

    private static EligibilityResponse.Condition policyBlocked(String code, String detail) {
        return EligibilityResponse.Condition.builder()
                .code(code).met(false).detail(detail).policyBlocked(true).build();
    }

    /** Internal result; the controller maps it to {@link EligibilityResponse}. */
    public record EligibilityResult(boolean eligible, List<EligibilityResponse.Condition> conditions) {

        /** Codes of the conditions that failed — for a refusal message. */
        public List<String> failedCodes() {
            return conditions.stream()
                    .filter(c -> !c.isMet())
                    .map(EligibilityResponse.Condition::getCode)
                    .toList();
        }

        public boolean blockedByPolicy() {
            return conditions.stream().anyMatch(c -> Boolean.TRUE.equals(c.getPolicyBlocked()));
        }
    }
}
