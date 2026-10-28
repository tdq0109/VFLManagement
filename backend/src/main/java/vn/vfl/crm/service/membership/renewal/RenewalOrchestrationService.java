package vn.vfl.crm.service.membership.renewal;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.membership.RenewalRequest;
import vn.vfl.crm.dto.membership.RenewalResponse;
import vn.vfl.crm.dto.sales.CreateOrderRequest;
import vn.vfl.crm.dto.sales.OrderItemRequest;
import vn.vfl.crm.dto.sales.OrderResponse;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.customer.Lead;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.*;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.sales.OrderService;

import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

/**
 * Starts a renewal: a new sales cycle for a member who already has a package (BE-10D).
 *
 * <h2>Renewal is a sale, not a change request</h2>
 * {@code ck_membership_change_requests_1} lists only extension, transfer, upgrade,
 * cancellation and free_activation — there is deliberately no {@code renewal} type. A renewal
 * creates a <strong>new package</strong> that has to be sold and paid for; an extension
 * lengthens the one that exists. This service therefore does not go through the change-request
 * workflow at all.
 *
 * <h2>What it does, and what it refuses to do</h2>
 * <ol>
 *   <li>Validates the source package (same tenant, renewable).</li>
 *   <li>Opens or reuses a {@code renewal} opportunity — a {@code leads} row with
 *       {@code opportunity_type = 'renewal'} and {@code source_membership_id}, exactly as the
 *       schema models it. Reusing an open one is what stops duplicate opportunities.</li>
 *   <li>Creates a <strong>draft</strong> order through the existing sales service.</li>
 * </ol>
 *
 * <p>It stops there. It does <strong>not</strong> confirm the order, does not record a payment
 * and does not grant. Money is confirmed by the finance flow and the new cycle is granted by
 * the existing {@code MembershipGrantService} once the order is confirmed — which is also what
 * keeps the new package's snapshots honest.
 *
 * <p>It never touches the source package's {@code valid_until}. Adding days to the old package
 * <em>and</em> granting a new one for the same request would bill once and deliver twice.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class RenewalOrchestrationService {

    /** Selling is a sales permission. {@code ORDER_CREATE} is seeded. */
    private static final String PERM_RENEW = "ORDER_CREATE";

    /** A renewal opportunity is still open while its lead has not been closed either way. */
    private static final List<String> OPEN_LEAD_STAGES =
            List.of("new", "assigned", "contacted", "appointment", "visited", "trial", "consulting");

    private final MembershipRepository membershipRepository;
    private final ProductVersionRepository productVersionRepository;
    private final LeadRepository leadRepository;
    private final OrderService orderService;
    private final OrderRepository orderRepository;
    private final RenewalPolicyProvider renewalPolicyProvider;
    private final PermissionEvaluator permissionEvaluator;
    private final AuditService auditService;

    @Transactional
    public RenewalResponse initiateRenewal(Long sourceMembershipId, RenewalRequest req) {
        TenantUserPrincipal principal = requirePrincipal();
        Long tenantId = principal.getActiveTenantId();

        Membership source = membershipRepository.findByTenantIdAndId(tenantId, sourceMembershipId)
                .orElseThrow(() -> new ResourceNotFoundException("Membership", sourceMembershipId));
        Long branchId = sellingBranchId(source);
        permissionEvaluator.requirePermission(principal, PERM_RENEW, branchId);

        RenewalPolicy policy = renewalPolicyProvider.forTenant(tenantId)
                .orElseThrow(() -> new PolicyViolationException("POLICY_NOT_CONFIGURED",
                        "Chưa tái tục được: chính sách tái tục chưa được duyệt/cấu hình "
                                + "(ngày bắt đầu chu kỳ mới, có cho chồng thời gian hay không)."));

        assertRenewable(source, policy);

        Customer customer = customerOf(source);
        ProductVersion target = productVersionRepository.findById(req.getProductVersionId())
                .filter(pv -> pv.getTenant().getId().equals(tenantId))
                .orElseThrow(() -> new FieldValidationException("productVersionId",
                        "Phiên bản sản phẩm không tồn tại trong tenant"));

        // Serialize per source package: two clerks renewing the same membership at once must
        // not both open an opportunity and both raise an order.
        membershipRepository.lockOrderItemGrant(0x524E5754, sourceMembershipId);

        Lead opportunity = findOrCreateRenewalOpportunity(tenantId, source, customer, branchId);

        Optional<Order> existingDraft = orderRepository
                .findFirstByTenantIdAndLeadIdAndStatus(tenantId, opportunity.getId(), "draft");
        if (existingDraft.isPresent()) {
            // Already started. Returning it is what stops a refreshed form creating a second
            // order for the same renewal.
            log.debug("Renewal for membership {} already has draft order {}",
                    sourceMembershipId, existingDraft.get().getId());
            return response(source, opportunity, existingDraft.get(), policy, true);
        }

        OrderItemRequest item = new OrderItemRequest();
        item.setProductVersionId(target.getId());
        item.setQuantity(req.getQuantity() != null ? req.getQuantity() : 1);
        item.setIsGift(false);

        CreateOrderRequest orderRequest = new CreateOrderRequest();
        orderRequest.setBranchId(branchId);
        orderRequest.setCustomerId(customer.getId());
        orderRequest.setLeadId(opportunity.getId());
        orderRequest.setChannel("contract");
        orderRequest.setNotes("Tái tục từ gói " + source.getMembershipNo());
        orderRequest.setItems(List.of(item));

        // Created as a draft by the sales service. Confirming it, and taking the money, stays
        // with the finance flow — this service never marks anything paid.
        OrderResponse created = orderService.createOrder(orderRequest);
        Order order = orderRepository.findByTenantIdAndId(tenantId, created.getId())
                .orElseThrow(() -> new IllegalStateException(
                        "Renewal order " + created.getId() + " not readable after creation"));

        auditService.log("Membership", sourceMembershipId, "INITIATE_RENEWAL", null,
                java.util.Map.of(
                        "sourceMembershipId", String.valueOf(sourceMembershipId),
                        "leadId", String.valueOf(opportunity.getId()),
                        "orderId", String.valueOf(order.getId()),
                        "productVersionId", String.valueOf(target.getId())),
                branchId);

        return response(source, opportunity, order, policy, false);
    }

    // ═══════════════════════════════════════════════════════════════
    // Validation
    // ═══════════════════════════════════════════════════════════════

    private void assertRenewable(Membership source, RenewalPolicy policy) {
        if (List.of("cancelled").contains(source.getStatus())) {
            throw new StateConflictException("SOURCE_NOT_RENEWABLE",
                    "Gói đã huỷ không tái tục được; cần bán mới");
        }
        OffsetDateTime now = OffsetDateTime.now();
        OffsetDateTime validUntil = source.getValidUntil();

        if (!policy.allowOverlap() && validUntil != null && validUntil.isAfter(now)) {
            // The source still has time on it. Whether a second cycle may run alongside is the
            // decision; with overlap off, the renewal waits.
            if (policy.startRule() == RenewalPolicy.StartRule.ON_ACTIVATION) {
                throw new PolicyViolationException("RENEWAL_WOULD_OVERLAP",
                        "Gói nguồn còn hạn tới " + validUntil
                                + " và chính sách không cho phép chồng thời gian");
            }
        }

        if (policy.openWindowDays() != null && validUntil != null) {
            long daysLeft = ChronoUnit.DAYS.between(now, validUntil);
            if (daysLeft > policy.openWindowDays()) {
                throw new PolicyViolationException("RENEWAL_TOO_EARLY",
                        "Còn " + daysLeft + " ngày; chỉ mở tái tục trong "
                                + policy.openWindowDays() + " ngày trước khi hết hạn");
            }
        }
    }

    private Customer customerOf(Membership source) {
        return Optional.ofNullable(source.getOrderItem())
                .map(OrderItem::getOrder)
                .map(Order::getCustomer)
                .orElseThrow(() -> new StateConflictException("SOURCE_NO_CUSTOMER",
                        "Gói nguồn không đọc được khách hàng"));
    }

    // ═══════════════════════════════════════════════════════════════
    // Opportunity
    // ═══════════════════════════════════════════════════════════════

    /**
     * One open renewal opportunity per source package.
     *
     * <p>{@code ck_v2_lead_source} requires a {@code source_membership_id} for any
     * non-{@code new_sale} opportunity, so the link is not optional — the lead records what is
     * being renewed, and that is also how the grant later learns which package this one
     * follows.
     */
    private Lead findOrCreateRenewalOpportunity(Long tenantId, Membership source,
                                                Customer customer, Long branchId) {
        Optional<Lead> open = leadRepository.findOpenRenewalForMembership(
                tenantId, source.getId(), OPEN_LEAD_STAGES);
        if (open.isPresent()) {
            return open.get();
        }

        Tenant tenant = new Tenant();
        tenant.setId(tenantId);
        Branch branch = new Branch();
        branch.setId(branchId);

        return leadRepository.save(Lead.builder()
                .tenant(tenant)
                .customer(customer)
                .branch(branch)
                .stage("new")
                .opportunityType("renewal")
                .sourceMembership(source)
                .build());
    }

    // ═══════════════════════════════════════════════════════════════
    // Response
    // ═══════════════════════════════════════════════════════════════

    private RenewalResponse response(Membership source, Lead opportunity, Order order,
                                     RenewalPolicy policy, boolean reused) {
        OffsetDateTime projectedStart =
                policy.startRule() == RenewalPolicy.StartRule.AFTER_SOURCE_ENDS
                        ? source.getValidUntil()
                        : null;
        return RenewalResponse.builder()
                .sourceMembershipId(String.valueOf(source.getId()))
                .sourceMembershipNo(source.getMembershipNo())
                .leadId(String.valueOf(opportunity.getId()))
                .orderId(String.valueOf(order.getId()))
                .orderStatus(order.getStatus())
                .projectedStartAt(projectedStart)
                .startRule(policy.startRule().name())
                .reusedExistingDraft(reused)
                .nextStep("Xác nhận đơn và thu tiền theo quy trình bán hàng, sau đó cấp gói "
                        + "qua /api/v1/membership-plans/grant với orderItemId của đơn này")
                .build();
    }

    private static Long sellingBranchId(Membership membership) {
        return Optional.ofNullable(membership.getOrderItem())
                .map(OrderItem::getOrder)
                .map(order -> order.getBranch() != null ? order.getBranch().getId() : null)
                .orElseThrow(() -> new StateConflictException("SOURCE_NO_BRANCH",
                        "Gói nguồn không đọc được chi nhánh bán"));
    }

    private static TenantUserPrincipal requirePrincipal() {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        if (principal == null) {
            throw new IllegalStateException("No authenticated principal in context");
        }
        return principal;
    }
}
