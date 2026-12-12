package vn.vfl.crm.service.membership;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.membership.*;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.membership.*;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.product.PlanBenefit;
import vn.vfl.crm.entity.product.PlanBranchAccess;
import vn.vfl.crm.entity.product.Product;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.*;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.hoivien.MemberProvisioningService;

import java.time.OffsetDateTime;
import java.util.*;

/**
 * Grant membership packages from a confirmed order item (BE-05).
 *
 * <p>One transaction produces, per instance: the {@code memberships} row with its policy
 * snapshots, the {@code membership_participants} row, the {@code membership_branch_access}
 * snapshot, the {@code membership_entitlements} rows snapshotted from {@code plan_benefits},
 * and the opening {@code usage_ledger} entries. Nothing is granted by calling member CRUD or
 * by writing a status directly.
 *
 * <h2>Policy</h2>
 * P03 (family / shared / per-person / bearer participant rules) is open. Its registered
 * default is "single participant per instance; bearer disabled", so anything that needs those
 * rules is refused with {@code POLICY_NOT_CONFIGURED} rather than guessed. The single-
 * participant case does not depend on P03 and is granted normally.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class MembershipGrantService {

    /** Advisory-lock namespace for grants, distinct from member provisioning. */
    private static final int LOCK_NAMESPACE = 0x47524E54; // "GRNT"

    /** Chính sách quota hợp lệ của gói nhiều người (D13). */
    private static final Set<String> QUOTA_POLICIES = Set.of("shared", "per_person");

    /** {@code retail} is sold, not granted as a package. */
    private static final Set<String> GRANTABLE_PRODUCT_TYPES =
            Set.of("membership", "pt_package", "class_pack", "day_pass", "pool_ticket");

    /**
     * Interim permission. The contract names {@code MEMBERSHIP_GRANT}, which is not seeded
     * (P06). {@code MEMBERSHIP_WRITE} — what the previous {@code @PreAuthorize} required — is
     * not seeded either, so in practice only the {@code hasRole('ADMIN')} bypass worked.
     * {@code MEMBER_MANAGE} is seeded and held by DIRECTOR/LEADER. See the BE-05 handoff.
     */
    private static final String PERM_GRANT = "MEMBER_MANAGE";

    private final MembershipRepository membershipRepository;
    private final OrderItemRepository orderItemRepository;
    private final MembershipParticipantRepository participantRepository;
    private final MembershipEntitlementRepository entitlementRepository;
    private final MembershipBranchAccessRepository branchAccessRepository;
    private final UsageLedgerRepository usageLedgerRepository;
    private final PlanBenefitRepository planBenefitRepository;
    private final PlanBranchAccessRepository planBranchAccessRepository;
    private final CustomerRepository customerRepository;
    private final MemberProvisioningService memberProvisioningService;
    private final PermissionEvaluator permissionEvaluator;
    private final MembershipDtoMapper mapper;
    private final AuditService auditService;

    // ═══════════════════════════════════════════════════════════════
    // Grant
    // ═══════════════════════════════════════════════════════════════

    @Transactional
    public GrantResponse grant(GrantRequest req) {
        return grant(req, true);
    }

    /**
     * Cấp gói như hệ quả của lệnh xác nhận thanh toán.
     *
     * <p>Caller phải là {@code ContractPaymentConfirmationService}, nơi đã kiểm
     * {@code PAYMENT_CONFIRM} tại đúng CLB bán. Không đòi thêm {@code MEMBER_MANAGE}: đây
     * không phải một quyết định cấp gói thủ công thứ hai. Endpoint công khai vẫn gọi
     * {@link #grant(GrantRequest)} và giữ nguyên hàng rào quyền của nó.
     */
    @Transactional
    public GrantResponse grantAfterPayment(GrantRequest req) {
        return grant(req, false);
    }

    private GrantResponse grant(GrantRequest req, boolean requireGrantPermission) {
        TenantUserPrincipal principal = requirePrincipal();
        Long tenantId = principal.getActiveTenantId();

        // ── 1. Load the order item inside the tenant ────────────────────
        OrderItem orderItem = orderItemRepository
                .findByTenantIdAndId(tenantId, req.getOrderItemId())
                .orElseThrow(() -> new ResourceNotFoundException("OrderItem", req.getOrderItemId()));

        Order order = orderItem.getOrder();
        if (order == null || order.getBranch() == null) {
            throw new StateConflictException("ORDER_INCOMPLETE",
                    "Order item " + req.getOrderItemId() + " has no order or selling branch");
        }
        Long branchId = order.getBranch().getId();

        // ── 2. Permission at the selling branch, no ADMIN bypass ────────
        if (requireGrantPermission) {
            permissionEvaluator.requirePermission(principal, PERM_GRANT, branchId);
        }

        // ── 3. The order must be confirmed ──────────────────────────────
        if (!"confirmed".equals(order.getStatus())) {
            throw new StateConflictException("ORDER_NOT_CONFIRMED",
                    "Chỉ cấp gói từ đơn đã xác nhận. Trạng thái hiện tại: " + order.getStatus());
        }

        // ── 4. The product must be a grantable package ──────────────────
        ProductVersion productVersion = orderItem.getProductVersion();
        if (productVersion == null || productVersion.getProduct() == null) {
            throw new StateConflictException("PRODUCT_VERSION_MISSING",
                    "Order item " + orderItem.getId() + " has no product version");
        }
        Product product = productVersion.getProduct();
        if (!GRANTABLE_PRODUCT_TYPES.contains(product.getProductType())) {
            throw new PolicyViolationException("PRODUCT_NOT_GRANTABLE",
                    "Sản phẩm loại '" + product.getProductType() + "' không cấp thành gói hội viên");
        }

        // ── 5. Serialize concurrent grants for this order item ──────────
        membershipRepository.lockOrderItemGrant(LOCK_NAMESPACE, orderItem.getId());

        // ── 6. Idempotency: the natural key is (tenant, order_item, instance) ──
        List<Membership> existing = membershipRepository
                .findByTenantIdAndOrderItemIdOrderByInstanceNoAsc(tenantId, orderItem.getId());

        int instanceCount = instanceCount(orderItem);
        List<ParticipantSpec> specs = resolveParticipants(req, order, productVersion, instanceCount);

        if (!existing.isEmpty()) {
            assertReplayMatches(tenantId, existing, specs, instanceCount);
            log.debug("Grant replay for order item {}: returning {} existing instance(s)",
                    orderItem.getId(), existing.size());
            return GrantResponse.builder()
                    .memberships(existing.stream().map(mapper::toResponse).toList())
                    .instanceCount(existing.size())
                    .idempotentReplay(true)
                    .build();
        }

        // ── 7. Create every instance in this one transaction ────────────
        List<PlanBenefit> benefits =
                planBenefitRepository.findByTenantIdAndProductVersionId(tenantId, productVersion.getId());
        List<PlanBranchAccess> planBranches =
                planBranchAccessRepository.findByTenantIdAndProductVersionId(tenantId, productVersion.getId());

        // Allocated once, up front: a per-instance re-read would hand every instance the same
        // number, because Hibernate does not auto-flush for the native max-suffix query and so
        // cannot see the rows this transaction has just inserted.
        List<String> membershipNos = allocateMembershipNos(tenantId, instanceCount);

        /* Family và không-Family dựng gói theo hai hình dạng khác nhau.
         *
         *   không-Family : N instance, mỗi instance MỘT người.  specs.size() == instanceCount
         *   Family       : MỘT instance, N người ngồi chung.    specs.size() == số participant
         *
         * §5.1: "một hợp đồng có gói Family, tất cả người dùng định danh có member; không tạo
         * hợp đồng riêng cho từng người". Cấp N gói cho N người nhà là đúng thứ câu đó cấm —
         * và nó cũng nhân quỹ lượt lên N lần với gói `shared`.
         */
        List<Membership> created = new ArrayList<>();
        if (laFamily(productVersion)) {
            Membership goiFamily = createInstance(tenantId, principal, orderItem, productVersion,
                    order, 1, specs.get(0), benefits, planBranches, membershipNos.get(0));
            // Người đầu tiên đã có ghế từ createInstance; phần còn lại ngồi cùng gói đó.
            for (int i = 1; i < specs.size(); i++) {
                themParticipant(tenantId, goiFamily, specs.get(i), order.getBranch().getId());
            }
            created.add(goiFamily);
        } else {
            for (int instanceNo = 1; instanceNo <= instanceCount; instanceNo++) {
                created.add(createInstance(tenantId, principal, orderItem, productVersion,
                        order, instanceNo, specs.get(instanceNo - 1), benefits, planBranches,
                        membershipNos.get(instanceNo - 1)));
            }
        }

        auditService.log("Membership", created.get(0).getId(), "GRANT", null,
                Map.of("orderItemId", String.valueOf(orderItem.getId()),
                        "instanceCount", String.valueOf(instanceCount),
                        "idempotencyKey", String.valueOf(req.getIdempotencyKey())),
                branchId);

        return GrantResponse.builder()
                .memberships(created.stream().map(mapper::toResponse).toList())
                .instanceCount(created.size())
                .idempotentReplay(false)
                .build();
    }

    /** Gói nhiều người: {@code maxParticipants > 1}. Chính sách quota đã được kiểm trước đó. */
    private static boolean laFamily(ProductVersion pv) {
        return pv.getMaxParticipants() != null && pv.getMaxParticipants() > 1;
    }

    /**
     * Thêm một người vào gói Family đã tạo.
     *
     * <p>Mỗi người vẫn cần hồ sơ member của riêng mình (§5.1 quy tắc 2: "tất cả người định danh
     * trong Family đều phải có customer và member riêng") — cái dùng chung là GÓI, không phải
     * danh tính.
     */
    private void themParticipant(Long tenantId, Membership membership, ParticipantSpec spec,
                                 Long sellingBranchId) {
        participantRepository.save(MembershipParticipant.builder()
                .tenant(membership.getTenant())
                .membership(membership)
                .customer(spec.customer())
                .isBearer(false)
                .validFrom(OffsetDateTime.now())
                .relationshipLabel(spec.relationshipLabel())
                .build());
        memberProvisioningService.ensureMemberForCustomer(spec.customer().getId(), sellingBranchId);
    }

    // ═══════════════════════════════════════════════════════════════
    // Instance creation
    // ═══════════════════════════════════════════════════════════════

    private Membership createInstance(Long tenantId, TenantUserPrincipal principal,
                                      OrderItem orderItem, ProductVersion pv, Order order,
                                      int instanceNo, ParticipantSpec spec,
                                      List<PlanBenefit> benefits, List<PlanBranchAccess> planBranches,
                                      String membershipNo) {
        Tenant tenant = reference(tenantId);

        Membership membership = Membership.builder()
                .tenant(tenant)
                .membershipNo(membershipNo)
                .orderItem(orderItem)
                .instanceNo(instanceNo)
                // A renewal order carries a 'renewal' lead naming the package it follows, so
                // the new cycle is traceable back to its source (BE-10D).
                .previousMembership(renewalSource(order))
                .status("pending")
                // Policy snapshots: what was sold, frozen at grant time. A later policy change
                // must not retroactively alter an already-sold package.
                .maxParticipantsSnapshot(pv.getMaxParticipants())
                .quotaPolicySnapshot(pv.getQuotaPolicy())
                .activationPaymentRatioSnapshot(pv.getActivationPaymentRatio())
                .activationMinAmountSnapshot(pv.getActivationMinAmount())
                .cancelCutoffMinutesSnapshot(pv.getCancelCutoffMinutes())
                .deductLateCancelSnapshot(pv.getDeductLateCancel())
                .deductNoShowSnapshot(pv.getDeductNoShow())
                .maxFreezeCountSnapshot(pv.getMaxFreezeCount())
                .maxFreezeDaysSnapshot(pv.getMaxFreezeDays())
                .build();
        membership = membershipRepository.save(membership);

        // The member profile is an output of the grant, reusing the existing customer.
        memberProvisioningService.ensureMemberForCustomer(
                spec.customer().getId(), order.getBranch().getId());

        OffsetDateTime validFrom = OffsetDateTime.now();
        MembershipParticipant participant = participantRepository.save(
                MembershipParticipant.builder()
                        .tenant(tenant)
                        .membership(membership)
                        .customer(spec.customer())
                        .isBearer(false)
                        .validFrom(validFrom)
                        .relationshipLabel(spec.relationshipLabel())
                        .build());

        // Branch access snapshot: the clubs this package may be used at, as sold. Falls back
        // to the selling branch when the plan lists none, so a package is never unusable.
        Set<Long> accessBranchIds = new LinkedHashSet<>();
        for (PlanBranchAccess planBranch : planBranches) {
            if (planBranch.getBranch() != null) {
                accessBranchIds.add(planBranch.getBranch().getId());
            }
        }
        if (accessBranchIds.isEmpty()) {
            accessBranchIds.add(order.getBranch().getId());
        }
        for (Long accessBranchId : accessBranchIds) {
            Branch branch = new Branch();
            branch.setId(accessBranchId);
            branchAccessRepository.save(MembershipBranchAccess.builder()
                    .tenant(tenant).membership(membership).branch(branch).build());
        }

        // Entitlements snapshotted from plan_benefits, plus the opening ledger entries.
        for (PlanBenefit benefit : benefits) {
            MembershipEntitlement entitlement = entitlementRepository.save(
                    MembershipEntitlement.builder()
                            .tenant(tenant)
                            .membership(membership)
                            // 'shared' spans the package; 'per_person' binds to the participant.
                            .participant("per_person".equals(benefit.getAllocationScope())
                                    ? participant : null)
                            .serviceType(benefit.getServiceType())
                            .usageKind(benefit.getUsageKind())
                            .isUnlimited(benefit.getTotalUnits() == null)
                            .initialUnitsSnapshot(benefit.getTotalUnits())
                            .unitsPerUse(benefit.getUnitsPerUse() != null ? benefit.getUnitsPerUse() : 1)
                            .dailyLimit(benefit.getDailyLimit())
                            .allowedWeekdays(benefit.getAllowedWeekdays())
                            .allowedStartTime(benefit.getAllowedStartTime())
                            .allowedEndTime(benefit.getAllowedEndTime())
                            .build());

            openLedger(tenantId, principal, membership, entitlement, benefit, orderItem, instanceNo);
        }

        return membership;
    }

    /**
     * Opening ledger entries. Append-only, and keyed deterministically so a replay writes
     * nothing new: {@code (tenant_id, idempotency_key)} is unique, and the key is derived from
     * the grant, never from a fresh UUID.
     */
    private void openLedger(Long tenantId, TenantUserPrincipal principal, Membership membership,
                            MembershipEntitlement entitlement, PlanBenefit benefit,
                            OrderItem orderItem, int instanceNo) {
        User actor = new User();
        actor.setId(principal.getUserId());
        OffsetDateTime now = OffsetDateTime.now();

        // Unlimited entitlements have no unit balance, so no opening entry.
        // ck_usage_ledger_4 also requires delta_units > 0 for 'grant'.
        Integer initialUnits = benefit.getTotalUnits();
        if (initialUnits != null && initialUnits > 0) {
            writeLedger(tenantId, actor, entitlement, "grant", initialUnits, now,
                    "Cấp gói từ order item " + orderItem.getId(),
                    ledgerKey("grant", orderItem.getId(), instanceNo, entitlement.getId()));
        }

        // Bonus sessions sold on the line are a separate, auditable entry.
        Integer bonusSessions = orderItem.getBonusSessions();
        if (bonusSessions != null && bonusSessions > 0 && "pt".equals(benefit.getUsageKind())) {
            writeLedger(tenantId, actor, entitlement, "bonus", bonusSessions, now,
                    "Buổi tặng kèm theo order item " + orderItem.getId(),
                    ledgerKey("bonus", orderItem.getId(), instanceNo, entitlement.getId()));
        }
    }

    private void writeLedger(Long tenantId, User actor, MembershipEntitlement entitlement,
                             String entryType, int deltaUnits, OffsetDateTime occurredAt,
                             String reason, String idempotencyKey) {
        if (usageLedgerRepository.findByTenantIdAndIdempotencyKey(tenantId, idempotencyKey).isPresent()) {
            return; // already written by an earlier attempt
        }
        usageLedgerRepository.save(UsageLedger.builder()
                .tenant(reference(tenantId))
                .entitlement(entitlement)
                .entryType(entryType)
                .deltaUnits(deltaUnits)
                .occurredAt(occurredAt)
                .createdBy(actor)
                .reason(reason)
                .idempotencyKey(idempotencyKey)
                .build());
    }

    private static String ledgerKey(String kind, Long orderItemId, int instanceNo, Long entitlementId) {
        return "grant:%d:%d:%s:%d".formatted(orderItemId, instanceNo, kind, entitlementId);
    }

    // ═══════════════════════════════════════════════════════════════
    // Participants and policy
    // ═══════════════════════════════════════════════════════════════

    /** One resolved participant per instance. */
    private record ParticipantSpec(Customer customer, String relationshipLabel) {}

    /**
     * Resolve who will use each instance.
     *
     * <p>The payer ({@code order.customer}) is only the default. An explicit
     * {@code participants} entry names a different, existing customer — the payer and the user
     * are different people and the model keeps them apart.
     *
     * <p>Everything P03 has not decided is refused here rather than guessed.
     */
    private List<ParticipantSpec> resolveParticipants(GrantRequest req, Order order,
                                                      ProductVersion pv, int instanceCount) {
        List<GrantRequest.Participant> requested =
                req.getParticipants() != null ? req.getParticipants() : List.of();

        for (GrantRequest.Participant participant : requested) {
            if (Boolean.TRUE.equals(participant.getIsBearer())) {
                throw new PolicyViolationException("POLICY_NOT_CONFIGURED",
                        "Vé vô danh (bearer) chưa được mở: chính sách P03 chưa được duyệt.");
            }
            if (participant.getCustomerId() == null) {
                throw new FieldValidationException("participants[].customerId",
                        "customerId là bắt buộc khi không phải vé vô danh");
            }
        }

        /* ─────────── Gói nhiều người (Family) ───────────
         *
         * Trước đây mọi gói có maxParticipants > 1 đều bị từ chối vì P03 chưa duyệt. Điều
         * P03/D13 thực sự còn thiếu KHÔNG phải "có được bán Family không" mà là "quỹ lượt
         * dùng chung hay riêng" — và câu đó nay có chỗ trả lời: ProductVersion.quotaPolicy.
         *
         * Nên điều kiện đổi từ "cấm Family" thành "Family phải nói rõ chính sách quota".
         * Thiếu cấu hình vẫn từ chối, vì không có nó thì hệ thống không tính đúng được quyền
         * lợi — và đoán theo tên sản phẩm hay theo số người là cách cấp sai quyền lợi.
         */
        Integer maxParticipants = pv.getMaxParticipants();
        boolean laFamily = maxParticipants != null && maxParticipants > 1;
        String quotaPolicy = pv.getQuotaPolicy();
        if (laFamily && (quotaPolicy == null || !QUOTA_POLICIES.contains(quotaPolicy))) {
            throw new PolicyViolationException("POLICY_NOT_CONFIGURED",
                    "Gói nhiều người (maxParticipants=" + maxParticipants + ") chưa cấu hình "
                            + "chính sách quota. Đặt quotaPolicy = 'shared' hoặc 'per_person' "
                            + "trên phiên bản sản phẩm trước khi bán (D13).");
        }
        if (laFamily && requested.size() > maxParticipants) {
            throw new FieldValidationException("participants",
                    "Số người sử dụng (" + requested.size() + ") vượt tối đa "
                            + maxParticipants + " của gói.");
        }
        if (laFamily) {
            /* Một người không được ngồi hai ghế của cùng một gói: quyền lợi sẽ đếm hai lần,
               và lúc chuyển nhượng thì không biết đang chuyển ghế nào. */
            Set<Long> daCo = new HashSet<>();
            for (GrantRequest.Participant participant : requested) {
                if (!daCo.add(participant.getCustomerId())) {
                    throw new FieldValidationException("participants",
                            "Khách " + participant.getCustomerId() + " xuất hiện hai lần trong "
                                    + "cùng một gói.");
                }
            }
        }

        if (requested.isEmpty()) {
            Customer payer = order.getCustomer();
            if (payer == null) {
                throw new FieldValidationException("participants",
                        "Đơn không có khách hàng; cần chỉ định participants cho gói");
            }
            Customer resolved = loadCustomer(payer.getId());
            return Collections.nCopies(instanceCount, new ParticipantSpec(resolved, null));
        }

        /* Gói Family: NHIỀU người trên MỘT gói, không phải nhiều gói mỗi người một cái.
           §5.1: "một hợp đồng có gói Family... không tạo hợp đồng riêng cho từng người". */
        if (laFamily) {
            List<ParticipantSpec> familySpecs = new ArrayList<>();
            for (GrantRequest.Participant participant : requested) {
                familySpecs.add(new ParticipantSpec(loadCustomer(participant.getCustomerId()),
                        participant.getRelationshipLabel()));
            }
            return familySpecs;
        }

        // One participant per instance: N instances need either 1 (same person for all) or N.
        if (requested.size() != 1 && requested.size() != instanceCount) {
            throw new FieldValidationException("participants",
                    "Số người dùng (" + requested.size() + ") phải là 1 hoặc bằng số lượng ("
                            + instanceCount + ")");
        }

        List<ParticipantSpec> specs = new ArrayList<>();
        for (int i = 0; i < instanceCount; i++) {
            GrantRequest.Participant participant =
                    requested.size() == 1 ? requested.get(0) : requested.get(i);
            specs.add(new ParticipantSpec(loadCustomer(participant.getCustomerId()),
                    participant.getRelationshipLabel()));
        }
        return specs;
    }

    /** Participants are selected from existing customers; the grant never creates one. */
    private Customer loadCustomer(Long customerId) {
        return customerRepository
                .findByTenantIdAndId(TenantContext.getCurrentTenantId(), customerId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer", customerId));
    }

    private static int instanceCount(OrderItem orderItem) {
        Integer quantity = orderItem.getQuantity();
        if (quantity == null || quantity < 1) {
            throw new StateConflictException("ORDER_ITEM_QUANTITY_INVALID",
                    "Order item " + orderItem.getId() + " has a non-positive quantity");
        }
        return quantity;
    }

    // ═══════════════════════════════════════════════════════════════
    // Idempotency
    // ═══════════════════════════════════════════════════════════════

    /**
     * A retry must return the earlier result; the same key with a different payload must not
     * quietly succeed.
     *
     * <p>The fingerprint is taken from what was actually persisted — the instance count and
     * the participant set — rather than from a stored copy of the request, so it stays true
     * even for grants created before this check existed.
     */
    private void assertReplayMatches(Long tenantId, List<Membership> existing,
                                     List<ParticipantSpec> specs, int instanceCount) {
        if (existing.size() != instanceCount) {
            throw new IdempotencyConflictException(
                    "Order item đã cấp " + existing.size() + " gói nhưng yêu cầu hiện tại là "
                            + instanceCount + " gói.");
        }

        List<Long> requestedCustomerIds = specs.stream()
                .map(spec -> spec.customer().getId())
                .toList();

        List<Long> persistedCustomerIds = new ArrayList<>();
        for (Membership membership : existing) {
            List<MembershipParticipant> participants =
                    participantRepository.findByTenantIdAndMembershipId(tenantId, membership.getId());
            persistedCustomerIds.add(participants.stream()
                    .filter(p -> p.getCustomer() != null)
                    .map(p -> p.getCustomer().getId())
                    .findFirst()
                    .orElse(null));
        }

        if (!requestedCustomerIds.equals(persistedCustomerIds)) {
            throw new IdempotencyConflictException(
                    "Order item đã được cấp cho người dùng khác. Yêu cầu lặp lại phải giữ nguyên "
                            + "danh sách người dùng.");
        }
    }

    // ═══════════════════════════════════════════════════════════════
    // Read
    // ═══════════════════════════════════════════════════════════════

    @Transactional(readOnly = true)
    public Page<MembershipResponse> list(Pageable pageable) {
        return list(null, pageable);
    }

    /**
     * Packages, optionally narrowed to one customer.
     *
     * <p>{@code customerId} null keeps the previous behaviour exactly, so existing callers are
     * unaffected. With it set, the query is {@code findForCustomer}: packages the customer
     * bought <em>or</em> is a participant of, because a family package is used by someone who
     * did not buy it.
     */
    @Transactional(readOnly = true)
    public Page<MembershipResponse> list(Long customerId, Pageable pageable) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Page<vn.vfl.crm.entity.membership.Membership> page = (customerId == null)
                ? membershipRepository.findByTenantId(tenantId, pageable)
                : membershipRepository.findForCustomer(tenantId, customerId, pageable);
        return page.map(mapper::toResponse);
    }

    @Transactional(readOnly = true)
    public MembershipResponse getById(Long id) {
        return membershipRepository.findByTenantIdAndId(TenantContext.getCurrentTenantId(), id)
                .map(mapper::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException("Membership", id));
    }

    // ═══════════════════════════════════════════════════════════════
    // Internal
    // ═══════════════════════════════════════════════════════════════

    /**
     * Allocate {@code count} distinct {@code MEM-nnnnnn} numbers in one pass.
     *
     * <p>Derived from the existing numbering while holding the order-item lock, with the
     * unique index {@code (tenant_id, membership_no)} as the backstop. The previous
     * implementation used {@code System.currentTimeMillis() % 1000000}, which collides
     * whenever two grants land in the same millisecond and wraps every ~17 minutes.
     */
    private List<String> allocateMembershipNos(Long tenantId, int count) {
        long next = membershipRepository.findMaxMembershipNoSuffix(tenantId);
        List<String> numbers = new ArrayList<>(count);
        while (numbers.size() < count) {
            next++;
            String candidate = "MEM-%06d".formatted(next);
            if (!membershipRepository.existsByTenantIdAndMembershipNo(tenantId, candidate)) {
                numbers.add(candidate);
            }
        }
        return numbers;
    }

    /**
     * The package this one renews, when the order was raised from a renewal opportunity.
     * {@code ck_memberships_6} forbids a package pointing at itself, which cannot happen here
     * because the source is always an older package.
     */
    private static Membership renewalSource(Order order) {
        if (order.getLead() == null) {
            return null;
        }
        var lead = order.getLead();
        return "renewal".equals(lead.getOpportunityType()) ? lead.getSourceMembership() : null;
    }

    private static Tenant reference(Long tenantId) {
        Tenant tenant = new Tenant();
        tenant.setId(tenantId);
        return tenant;
    }

    private static TenantUserPrincipal requirePrincipal() {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        if (principal == null) {
            throw new IllegalStateException("No authenticated principal in context");
        }
        return principal;
    }
}
