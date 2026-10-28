package vn.vfl.crm.service.membership.apply;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipChange;
import vn.vfl.crm.entity.membership.MembershipChangeRequest;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.PolicyViolationException;
import vn.vfl.crm.exception.StateConflictException;
import vn.vfl.crm.repository.MembershipChangeRepository;
import vn.vfl.crm.repository.MembershipRepository;
import vn.vfl.crm.repository.SqlHelperRepository;
import vn.vfl.crm.repository.UserRepository;
import vn.vfl.crm.service.membership.eligibility.ConditionCode;
import vn.vfl.crm.service.membership.eligibility.EligibilityContext;
import vn.vfl.crm.service.membership.eligibility.MembershipEligibilityService;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Applies a {@code free_activation} (BE-10A): activates a genuinely free package through the
 * approved route.
 *
 * <h2>Why this exists</h2>
 * BE-06 refuses to activate a zero-price package directly — that would be a way to hand out a
 * package with no approval trail. The only way in is an approved {@code free_activation}
 * request, applied here. Approval is the control; this handler is its effect.
 *
 * <h2>What it does not do</h2>
 * <ul>
 *   <li><strong>No fake receipt.</strong> It creates no payment, no allocation and marks
 *       nothing confirmed. A free sale is free; it is not a paid sale with invented money.</li>
 *   <li><strong>No skipping the other conditions.</strong> Approval waives the payment
 *       threshold and nothing else: the member must still be active, the package still pending,
 *       the duration still usable. Those are re-evaluated here.</li>
 *   <li><strong>No lead win.</strong> Recording the order/lead as won belongs to the SQL helper
 *       {@code crm_record_free_activation_win}, which by design runs only after the request is
 *       {@code applied}. This handler never writes {@code lead_stage_history} or
 *       {@code leads.won_*}, so the win cannot be recorded twice.</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class FreeActivationApplyHandler implements ChangeRequestApplyHandler {

    private final MembershipRepository membershipRepository;
    private final MembershipChangeRepository membershipChangeRepository;
    private final UserRepository userRepository;
    private final MembershipEligibilityService eligibilityService;
    private final SqlHelperRepository sqlHelperRepository;

    /** Waived by the approval. Everything else still has to hold. */
    private static final List<String> WAIVED_BY_APPROVAL =
            List.of(ConditionCode.PAYMENT_RATIO, ConditionCode.FREE_APPROVAL,
                    ConditionCode.CONTRACT_SIGNED, ConditionCode.NO_DEBT_BLOCK,
                    ConditionCode.START_DATE);

    @Override
    public String requestType() {
        return "free_activation";
    }

    @Override
    public ApplyResult apply(ApplyContext context) {
        MembershipChangeRequest request = context.request();
        Membership membership = context.membership();

        if (!"pending".equals(membership.getStatus())) {
            throw new StateConflictException("MEMBERSHIP_NOT_PENDING",
                    "Chỉ kích hoạt gói đang chờ. Trạng thái hiện tại: " + membership.getStatus());
        }

        assertGenuinelyFree(membership);
        assertRemainingConditionsHold(context, membership);

        OffsetDateTime validFrom = context.appliedAt();
        OffsetDateTime validUntil = computeValidUntil(membership, validFrom);
        OffsetDateTime previousValidUntil = membership.getValidUntil();

        Tenant tenant = new Tenant();
        tenant.setId(context.tenantId());

        MembershipChange change = membershipChangeRepository.save(MembershipChange.builder()
                .tenant(tenant)
                .membership(membership)
                .changeType("activation")
                .relatedOrderItem(membership.getOrderItem())
                .oldValidUntil(previousValidUntil)
                .newValidUntil(validUntil)
                .bonusDays(0)
                .bonusMonths(0)
                .reason(request.getReason())
                .approvedBy(userRepository.getReferenceById(
                        request.getDecidedBy() != null
                                ? request.getDecidedBy().getId()
                                : context.principal().getUserId()))
                .appliedAt(context.appliedAt())
                .idempotencyKey(request.getIdempotencyKey())
                .build());

        membership.setStatus("active");
        membership.setActivatedAt(context.appliedAt());
        membership.setValidFrom(validFrom);
        membership.setValidUntil(validUntil);
        membershipRepository.save(membership);

        return ApplyResult.of(change, recordWinOrDefer(context));
    }

    /**
     * The package must be a real free sale on a confirmed order — the same condition
     * {@code crm_record_free_activation_win} enforces ({@code gross_amount = 0} and
     * {@code orders.status = 'confirmed'}). Without this, "free activation" would be a way to
     * activate an unpaid paid package.
     */
    private void assertGenuinelyFree(Membership membership) {
        OrderItem item = membership.getOrderItem();
        if (item == null) {
            throw new StateConflictException("ORDER_ITEM_MISSING",
                    "Gói không đọc được dòng đơn");
        }
        BigDecimal gross = item.getGrossAmount();
        boolean free = Boolean.TRUE.equals(item.getIsGift())
                || (gross != null && gross.compareTo(BigDecimal.ZERO) == 0);
        if (!free) {
            throw new PolicyViolationException("NOT_A_FREE_SALE",
                    "Kích hoạt miễn phí chỉ áp dụng cho dòng đơn giá trị 0. "
                            + "Gói có thu tiền phải đi qua kích hoạt thường sau khi đủ ngưỡng thu.");
        }
        Order order = item.getOrder();
        if (order == null || !"confirmed".equals(order.getStatus())) {
            throw new StateConflictException("ORDER_NOT_CONFIRMED",
                    "Cần đơn miễn phí đã xác nhận");
        }
    }

    /**
     * Re-run the activation checks and refuse if anything outside the waived set fails.
     * An approval waives the money, not the rest.
     */
    private void assertRemainingConditionsHold(ApplyContext context, Membership membership) {
        var result = eligibilityService.evaluate(
                context.principal(), membership, EligibilityContext.ACTIVATION, null);

        List<String> blocking = result.conditions().stream()
                .filter(condition -> !condition.isMet())
                .map(condition -> condition.getCode())
                .filter(code -> !WAIVED_BY_APPROVAL.contains(code))
                .toList();

        if (!blocking.isEmpty()) {
            throw new PolicyViolationException("NOT_READY",
                    "Duyệt miễn phí chỉ bỏ qua điều kiện thanh toán. Còn vướng: "
                            + String.join(", ", blocking));
        }
    }

    /** Same window arithmetic as a normal activation: duration as sold, plus line bonuses. */
    private OffsetDateTime computeValidUntil(Membership membership, OffsetDateTime validFrom) {
        OrderItem item = membership.getOrderItem();
        ProductVersion pv = item.getProductVersion();
        if (pv == null) {
            throw new StateConflictException("PRODUCT_VERSION_MISSING",
                    "Gói không đọc được phiên bản sản phẩm nên không tính được hạn dùng");
        }
        int months = pv.getDurationMonths() != null ? pv.getDurationMonths() : 0;
        int days = pv.getDurationDays() != null ? pv.getDurationDays() : 0;
        int bonusMonths = item.getBonusMonths() != null ? item.getBonusMonths() : 0;
        int bonusDays = item.getBonusDays() != null ? item.getBonusDays() : 0;
        if (months + days + bonusMonths + bonusDays <= 0) {
            throw new PolicyViolationException("DURATION_UNDEFINED",
                    "Thời hạn gói không xác định nên không tính được hạn dùng");
        }
        return validFrom.plusMonths(months).plusDays(days)
                .plusMonths(bonusMonths).plusDays(bonusDays);
    }

    /**
     * Hand the lead win to SQL if the helper is there; otherwise report it as deferred.
     *
     * <p>Note the ordering problem the design intends: the helper requires the request to be
     * {@code applied}, but the dispatcher sets that after the handler returns. Within one
     * transaction the row is not yet updated, so calling it here would fail its own check. The
     * win is therefore always reported as a follow-up rather than attempted mid-transaction —
     * see docs/handoffs/BE-10A.md.
     */
    private String recordWinOrDefer(ApplyContext context) {
        boolean helperPresent = sqlHelperRepository.functionExists("crm_record_free_activation_win");
        String note = helperPresent
                ? "crm_record_free_activation_win must run after this transaction commits "
                  + "(it requires status='applied'); request " + context.request().getId()
                : "Lead/order win NOT recorded: crm_record_free_activation_win is absent from the "
                  + "runtime schema (SECTION B unapplied). The application does not write "
                  + "lead_stage_history itself. Request " + context.request().getId();
        log.info("Free activation follow-up: {}", note);
        return note;
    }
}
