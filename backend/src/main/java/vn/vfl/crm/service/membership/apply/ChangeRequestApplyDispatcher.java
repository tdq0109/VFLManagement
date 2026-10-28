package vn.vfl.crm.service.membership.apply;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.membership.ChangeRequestResponse;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipChangeRequest;
import vn.vfl.crm.exception.PolicyViolationException;
import vn.vfl.crm.exception.ResourceNotFoundException;
import vn.vfl.crm.repository.MembershipChangeRequestRepository;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.membership.ChangeRequestService;
import vn.vfl.crm.service.membership.MembershipDtoMapper;

import java.time.OffsetDateTime;
import java.util.*;

/**
 * Applies an approved change request (BE-10A).
 *
 * <p>One transaction, one transition. The dispatcher owns everything common to every request
 * type — permission, locking, preconditions, the move to {@code applied}, the audit entry —
 * and delegates only the type-specific mutation to a {@link ChangeRequestApplyHandler}.
 *
 * <p>Handlers are discovered by Spring, so BE-10B/C/D add a type by adding a component. The
 * dispatcher needs no change and cannot be bypassed: a type with no handler is refused rather
 * than silently reported as applied.
 */
@Service
@Slf4j
public class ChangeRequestApplyDispatcher {

    /**
     * Applying is its own grant, separate from requesting and from approving. Like
     * {@code MEMBERSHIP_CHANGE_APPROVE} (BE-09 § 4) it is deliberately <strong>not</strong>
     * aliased to a seeded code: P06 has not decided who may apply, and self-granting that in
     * code is exactly the decision this ticket must not take. Until P06 seeds it, apply
     * refuses for everyone.
     */
    public static final String PERM_APPLY = ChangeRequestService.PERM_APPLY;

    /** ORD-06: kiểm đơn phí của yêu cầu đã thu đủ trước khi áp dụng. */
    @org.springframework.beans.factory.annotation.Autowired
    private vn.vfl.crm.service.sales.PhiYeuCauService phiYeuCau;

    private final Map<String, ChangeRequestApplyHandler> handlers;
    private final vn.vfl.crm.service.sales.contract.phuluc.ContractAddendumService addendumService;
    private final RequestApplicabilityGuard applicabilityGuard;
    private final MembershipChangeRequestRepository changeRequestRepository;
    private final PermissionEvaluator permissionEvaluator;
    private final AuditService auditService;
    private final MembershipDtoMapper mapper;

    public ChangeRequestApplyDispatcher(List<ChangeRequestApplyHandler> handlerList,
                                        RequestApplicabilityGuard applicabilityGuard,
                                        MembershipChangeRequestRepository changeRequestRepository,
                                        PermissionEvaluator permissionEvaluator,
                                        AuditService auditService,
                                        MembershipDtoMapper mapper,
                                        vn.vfl.crm.service.sales.contract.phuluc.ContractAddendumService addendumService) {
        Map<String, ChangeRequestApplyHandler> byType = new LinkedHashMap<>();
        for (ChangeRequestApplyHandler handler : handlerList) {
            ChangeRequestApplyHandler clash = byType.put(handler.requestType(), handler);
            if (clash != null) {
                throw new IllegalStateException(
                        "Two apply handlers registered for " + handler.requestType());
            }
        }
        this.handlers = Map.copyOf(byType);
        this.applicabilityGuard = applicabilityGuard;
        this.changeRequestRepository = changeRequestRepository;
        this.permissionEvaluator = permissionEvaluator;
        this.auditService = auditService;
        this.mapper = mapper;
        this.addendumService = addendumService;
        log.info("Change request apply handlers registered: {}", this.handlers.keySet());
    }

    /** Types that can be applied today. The FE uses this to avoid offering a dead button. */
    public Set<String> supportedTypes() {
        return handlers.keySet();
    }

    @Transactional
    public ChangeRequestResponse apply(Long requestId) {
        TenantUserPrincipal principal = requirePrincipal();
        Long tenantId = principal.getActiveTenantId();
        OffsetDateTime appliedAt = OffsetDateTime.now();

        // Read once, unlocked, only to find the branch the permission is checked at.
        MembershipChangeRequest peek = changeRequestRepository
                .findByTenantIdAndId(tenantId, requestId)
                .orElseThrow(() -> new ResourceNotFoundException("ChangeRequest", requestId));
        Long branchId = sellingBranchId(peek.getMembership());
        permissionEvaluator.requirePermission(principal, PERM_APPLY, branchId);

        // Idempotent replay: an already-applied request returns its result and does nothing.
        // This is checked before the lock so a retry is cheap, and again under the lock below.
        if ("applied".equals(peek.getStatus())) {
            log.debug("Apply replay for request {}: already applied", requestId);
            return mapper.toResponse(peek);
        }

        ChangeRequestApplyHandler handler = handlers.get(peek.getRequestType());
        if (handler == null) {
            // No handler means the branch is not built yet. Refusing is the honest answer;
            // marking it applied would claim work that never happened.
            throw new PolicyViolationException("APPLY_NOT_IMPLEMENTED",
                    "Chưa hỗ trợ áp dụng loại yêu cầu '" + peek.getRequestType()
                            + "'. Hiện hỗ trợ: " + String.join(", ", handlers.keySet()));
        }

        // Lock the request first and re-read its status: between the peek above and the lock,
        // a concurrent transaction may have applied it. That is a replay, not an error — the
        // assertion below would otherwise reject it as "not approved", which is true but
        // unhelpful to a client that simply retried.
        MembershipChangeRequest locked0 = applicabilityGuard.lockRequest(tenantId, requestId);
        if ("applied".equals(locked0.getStatus())) {
            log.debug("Apply race for request {}: another transaction applied it first", requestId);
            return mapper.toResponse(locked0);
        }

        // Locks both rows and asserts approved + effective + unchanged package.
        RequestApplicabilityGuard.Locked locked =
                applicabilityGuard.lockAndAssert(tenantId, requestId, appliedAt);
        MembershipChangeRequest request = locked.request();
        Membership membership = locked.membership();
        // Có phụ lục thì phải KÝ trước khi áp dụng: thay đổi gói là thay đổi hợp đồng.
        addendumService.yeuCauDaKy(tenantId, requestId);
        /* BR-53 / AC-043 / AC-104: còn đơn phí (chuyển nhượng, gia hạn có phí) chưa thu đủ thì
           chưa áp dụng — FEE_NOT_PAID. Không có đơn phí (miễn phí) thì qua. */
        phiYeuCau.kiemDaThuYeuCau(tenantId, requestId);

        ApplyResult result = handler.apply(
                new ApplyContext(principal, request, membership, appliedAt));

        if (result == null || result.change() == null) {
            // ck_membership_change_requests_5 ties 'applied' to a real change row. A handler
            // that produced none has not applied anything.
            throw new IllegalStateException(
                    "Handler for " + request.getRequestType() + " returned no membership change");
        }

        // The single transition, owned here and nowhere else.
        request.setStatus("applied");
        request.setAppliedChange(result.change());
        request.setAppliedAt(appliedAt);
        changeRequestRepository.save(request);
        addendumService.hoanTat(tenantId, requestId, appliedAt);

        Map<String, String> after = new LinkedHashMap<>();
        after.put("status", "applied");
        after.put("changeId", String.valueOf(result.change().getId()));
        after.put("appliedAt", String.valueOf(appliedAt));
        if (!result.followUps().isEmpty()) {
            after.put("followUps", String.join("; ", result.followUps()));
        }
        auditService.log("MembershipChangeRequest", request.getId(), "APPLY", "approved",
                after, branchId);

        if (!result.followUps().isEmpty()) {
            log.info("Request {} applied with deferred follow-ups: {}",
                    requestId, result.followUps());
        }
        return mapper.toResponse(request);
    }

    private static Long sellingBranchId(Membership membership) {
        return Optional.ofNullable(membership)
                .map(Membership::getOrderItem)
                .map(item -> item.getOrder())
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
