package vn.vfl.crm.service.membership;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.membership.ChangeRequestDecisionCommand;
import vn.vfl.crm.dto.membership.ChangeRequestResponse;
import vn.vfl.crm.dto.membership.ChangeRequestSubmitCommand;
import vn.vfl.crm.dto.membership.EligibilityResponse;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipChangeRequest;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.*;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.membership.eligibility.MembershipEligibilityService;

import java.time.OffsetDateTime;
import java.util.*;

/**
 * Membership change requests (BE-09): submit, queue, decide.
 *
 * <p><strong>Approving records a decision. It does not change the package.</strong> Applying
 * is a separate step owned by HV10 and not implemented here — so nothing in this service ever
 * sets {@code applied}, writes {@code applied_change_id} or touches a membership.
 * {@code ck_..._5} makes {@code applied} inseparable from a real change row, which is what
 * stops an "applied" status from being faked.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ChangeRequestService {

    /** Submit a request. Contract code {@code MEMBERSHIP_CHANGE_REQUEST}; unseeded (P06). */
    private static final String PERM_REQUEST = "MEMBER_MANAGE";

    /**
     * Decide a request. The contract code is {@code MEMBERSHIP_CHANGE_APPROVE}, deliberately
     * <strong>not</strong> seeded and deliberately <strong>not</strong> aliased to a seeded
     * one: P06 has not decided who may approve, and self-granting production approval rights
     * would be exactly the decision this ticket must not take. Until P06 seeds it, approve and
     * reject are refused for everyone. See the BE-09 handoff.
     */
    public static final String PERM_APPROVE = "MEMBERSHIP_CHANGE_APPROVE";

    /** Apply an approved request — HV10. Referenced only for allowedActions. */
    public static final String PERM_APPLY = "MEMBERSHIP_CHANGE_APPLY";

    private static final Set<String> TYPES = Set.of(
            "extension", "transfer", "upgrade", "cancellation", "free_activation");

    /** Only one undecided request per package at a time. */
    private static final List<String> OPEN_STATUSES = List.of("requested");

    private final MembershipChangeRequestRepository changeRequestRepository;
    private final MembershipRepository membershipRepository;
    private final MembershipParticipantRepository participantRepository;
    private final CustomerRepository customerRepository;
    private final ProductVersionRepository productVersionRepository;
    private final UserRepository userRepository;
    private final PermissionEvaluator permissionEvaluator;
    private final AuditService auditService;
    private final MembershipDtoMapper mapper;
    private final ObjectMapper objectMapper;

    // ═══════════════════════════════════════════════════════════════
    // Submit
    // ═══════════════════════════════════════════════════════════════

    @Transactional
    public ChangeRequestResponse submit(ChangeRequestSubmitCommand cmd) {
        TenantUserPrincipal principal = requirePrincipal();
        Long tenantId = principal.getActiveTenantId();

        if (!TYPES.contains(cmd.getRequestType())) {
            throw new FieldValidationException("requestType",
                    "Loại yêu cầu không hợp lệ. Hợp lệ: " + String.join(", ", TYPES));
        }

        Membership membership = membershipRepository
                .findByTenantIdAndId(tenantId, cmd.getMembershipId())
                .orElseThrow(() -> new ResourceNotFoundException("Membership", cmd.getMembershipId()));
        Long branchId = sellingBranchId(membership);
        permissionEvaluator.requirePermission(principal, PERM_REQUEST, branchId);

        // Replay before any validation: a retry must return the earlier result, not re-argue.
        Optional<MembershipChangeRequest> replay = changeRequestRepository
                .findByTenantIdAndIdempotencyKey(tenantId, cmd.getIdempotencyKey());
        if (replay.isPresent()) {
            MembershipChangeRequest existing = replay.get();
            if (!existing.getMembership().getId().equals(cmd.getMembershipId())
                    || !existing.getRequestType().equals(cmd.getRequestType())) {
                throw new IdempotencyConflictException(
                        "idempotencyKey đã dùng cho một yêu cầu khác");
            }
            return toResponse(principal, existing);
        }

        TypedPayload payload = validateTyped(tenantId, cmd);

        changeRequestRepository.lockMembershipRequests(0x43485247, cmd.getMembershipId());

        if (changeRequestRepository.countByTenantIdAndMembershipIdAndStatusIn(
                tenantId, cmd.getMembershipId(), OPEN_STATUSES) > 0) {
            throw new StateConflictException("CHANGE_REQUEST_ALREADY_OPEN",
                    "Gói đã có một yêu cầu đang chờ quyết định");
        }

        Tenant tenant = new Tenant();
        tenant.setId(tenantId);
        User requestedBy = userRepository.getReferenceById(principal.getUserId());
        OffsetDateTime now = OffsetDateTime.now();

        MembershipChangeRequest request = MembershipChangeRequest.builder()
                .tenant(tenant)
                .membership(membership)
                .requestType(cmd.getRequestType())
                .status("requested")
                .requestedBy(requestedBy)
                .requestedAt(now)
                .effectiveAt(cmd.getEffectiveAt() != null ? cmd.getEffectiveAt() : now)
                // The version of the package the requester actually looked at. HV10 compares
                // it at apply time to see whether the package moved underneath the request.
                .expectedMembershipUpdatedAt(cmd.getExpectedVersion())
                .reason(cmd.getReason())
                .newCustomer(payload.newCustomer())
                .proposedValidUntil(cmd.getProposedValidUntil())
                .proposal(payload.proposalJson())
                .transferFeeAmount(payload.transferFeeAmount())
                .transferFeeReason(payload.transferFeeReason())
                .idempotencyKey(cmd.getIdempotencyKey())
                .build();

        request = changeRequestRepository.save(request);

        auditService.log("MembershipChangeRequest", request.getId(), "SUBMIT", null,
                Map.of("membershipId", String.valueOf(cmd.getMembershipId()),
                        "requestType", cmd.getRequestType(),
                        "idempotencyKey", cmd.getIdempotencyKey()),
                branchId);

        return toResponse(principal, request);
    }

    /** What validation produced: the resolved FK plus the JSONB to store. */
    private record TypedPayload(Customer newCustomer, String proposalJson,
                                java.math.BigDecimal transferFeeAmount,
                                String transferFeeReason) {}

    /**
     * Per-type validation, done here rather than left to the database.
     *
     * <p>{@code ck_..._7} and {@code ck_..._8} would catch a missing destination or date, but
     * only as a constraint violation at insert — a 409 with no field attached. Checking here
     * gives the caller a named field to fix.
     *
     * <p>{@code oldParticipantId} and {@code targetProductVersionId} have no columns on the
     * table, so they are stored in {@code proposal} and read back out of it. That is what
     * closes the gap BE-02 recorded when it had to report them as always null.
     */
    private TypedPayload validateTyped(Long tenantId, ChangeRequestSubmitCommand cmd) {
        Map<String, Object> proposal = new LinkedHashMap<>();
        if (cmd.getProposal() != null) {
            proposal.putAll(cmd.getProposal());
        }
        Customer newCustomer = null;
        java.math.BigDecimal transferFee = null;
        String transferFeeReason = null;

        switch (cmd.getRequestType()) {
            case "extension" -> {
                if (cmd.getProposedValidUntil() == null) {
                    throw new FieldValidationException("proposedValidUntil",
                            "Gia hạn cần ngày hết hạn mới");
                }
            }
            case "transfer" -> {
                if (cmd.getNewCustomerId() == null) {
                    throw new FieldValidationException("newCustomerId",
                            "Chuyển nhượng cần khách hàng nhận");
                }
                if (cmd.getOldParticipantId() == null) {
                    throw new FieldValidationException("oldParticipantId",
                            "Chuyển nhượng cần người dùng hiện tại được thay thế");
                }
                newCustomer = customerRepository
                        .findByTenantIdAndId(tenantId, cmd.getNewCustomerId())
                        .orElseThrow(() -> new FieldValidationException("newCustomerId",
                                "Khách hàng nhận không tồn tại trong tenant"));
                var participant = participantRepository
                        .findByTenantIdAndMembershipId(tenantId, cmd.getMembershipId()).stream()
                        .filter(p -> p.getId().equals(cmd.getOldParticipantId()))
                        .findFirst()
                        .orElseThrow(() -> new FieldValidationException("oldParticipantId",
                                "Người dùng này không thuộc gói"));
                proposal.put("oldParticipantId", String.valueOf(participant.getId()));

                /* Phí chuyển nhượng: số tiền NHẬP TAY (P05 đã được chốt là nhập, không tính
                   bằng công thức). Kiểm ở đây để lỗi chỉ đúng field, thay vì để ràng buộc DB
                   ck_mcr_transfer_fee ném ra một thông điệp không ai đọc được. */
                transferFee = cmd.getTransferFeeAmount();
                if (transferFee != null) {
                    if (transferFee.signum() < 0) {
                        throw new FieldValidationException("transferFeeAmount",
                                "Phí chuyển nhượng không được âm");
                    }
                    transferFee = transferFee.setScale(2, java.math.RoundingMode.HALF_UP);
                    if (transferFee.signum() > 0
                            && (cmd.getTransferFeeReason() == null
                                || cmd.getTransferFeeReason().isBlank())) {
                        throw new FieldValidationException("transferFeeReason",
                                "Có thu phí chuyển nhượng thì phải nhập lý do");
                    }
                    transferFeeReason = transferFee.signum() > 0
                            ? cmd.getTransferFeeReason().trim() : null;
                }
            }
            case "upgrade" -> {
                if (cmd.getTargetProductVersionId() == null) {
                    throw new FieldValidationException("targetProductVersionId",
                            "Nâng cấp cần phiên bản sản phẩm đích");
                }
                var target = productVersionRepository.findById(cmd.getTargetProductVersionId())
                        .filter(pv -> pv.getTenant().getId().equals(tenantId))
                        .orElseThrow(() -> new FieldValidationException("targetProductVersionId",
                                "Phiên bản sản phẩm đích không tồn tại trong tenant"));
                proposal.put("targetProductVersionId", String.valueOf(target.getId()));
            }
            // cancellation and free_activation need only the reason, already validated.
            default -> { }
        }

        try {
            return new TypedPayload(newCustomer, objectMapper.writeValueAsString(proposal),
                    transferFee, transferFeeReason);
        } catch (Exception e) {
            throw new FieldValidationException("proposal", "Không đọc được dữ liệu đề xuất");
        }
    }

    // ═══════════════════════════════════════════════════════════════
    // Queue
    // ═══════════════════════════════════════════════════════════════

    /**
     * The approval queue.
     *
     * <p>Restricted to the branches the caller may act at, so neither the rows nor the total
     * can reveal a request at another club. A caller with no grant anywhere is denied rather
     * than shown an empty queue.
     */
    @Transactional(readOnly = true)
    public Page<ChangeRequestResponse> list(String status, Long membershipId, Pageable pageable) {
        TenantUserPrincipal principal = requirePrincipal();
        Long tenantId = principal.getActiveTenantId();

        Optional<Set<Long>> branchFilter = grantedBranches(principal, PERM_REQUEST);
        if (branchFilter.isPresent() && branchFilter.get().isEmpty()) {
            throw new InsufficientScopeException(PERM_REQUEST, null);
        }

        return changeRequestRepository
                .findQueue(tenantId, status, membershipId, branchFilter.orElse(null), pageable)
                .map(cr -> toResponse(principal, cr));
    }

    @Transactional(readOnly = true)
    public ChangeRequestResponse getById(Long requestId) {
        TenantUserPrincipal principal = requirePrincipal();
        return toResponse(principal, loadInScope(principal, requestId));
    }

    // ═══════════════════════════════════════════════════════════════
    // Decisions
    // ═══════════════════════════════════════════════════════════════

    @Transactional
    public ChangeRequestResponse approve(Long requestId, ChangeRequestDecisionCommand cmd) {
        return decide(requestId, cmd, "approved");
    }

    @Transactional
    public ChangeRequestResponse reject(Long requestId, ChangeRequestDecisionCommand cmd) {
        return decide(requestId, cmd, "rejected");
    }

    private ChangeRequestResponse decide(Long requestId, ChangeRequestDecisionCommand req,
                                         String target) {
        TenantUserPrincipal principal = requirePrincipal();
        ChangeRequestDecisionCommand cmd = req != null ? req : new ChangeRequestDecisionCommand();

        MembershipChangeRequest request = loadInScope(principal, requestId);
        Long branchId = sellingBranchId(request.getMembership());

        // Approving is its own grant, at the branch of the package. Unseeded today, so this
        // refuses for everyone until P06 — which is the intended fail-closed default.
        permissionEvaluator.requirePermission(principal, PERM_APPROVE, branchId);

        // Requester ≠ approver. The contract names this as P06's default, and it is the one
        // control that is meaningful even before the rest of P06 lands.
        if (request.getRequestedBy() != null
                && Objects.equals(request.getRequestedBy().getId(), principal.getUserId())) {
            throw new PolicyViolationException("SELF_APPROVAL_FORBIDDEN",
                    "Người gửi yêu cầu không được tự duyệt yêu cầu của mình");
        }

        if (target.equals(request.getStatus())) {
            return toResponse(principal, request); // idempotent repeat
        }
        if (!"requested".equals(request.getStatus())) {
            throw new StateConflictException("CHANGE_REQUEST_NOT_PENDING",
                    "Chỉ quyết định yêu cầu ở trạng thái requested. Hiện tại: " + request.getStatus());
        }
        VersionCheckHelper.assertNotStale(request.getUpdatedAt(), cmd.getExpectedVersion());

        if ("rejected".equals(target) && (cmd.getReason() == null || cmd.getReason().isBlank())) {
            // ck_..._4 makes decision_reason NOT NULL for a rejected row.
            throw new FieldValidationException("reason", "Lý do là bắt buộc khi từ chối");
        }

        request.setStatus(target);
        request.setDecidedBy(userRepository.getReferenceById(principal.getUserId()));
        request.setDecidedAt(OffsetDateTime.now());
        request.setDecisionReason(cmd.getReason());
        changeRequestRepository.save(request);

        // Nothing else. Approving records a decision; the package is untouched until HV10
        // applies it, and 'applied' cannot be set without a real membership_changes row.
        auditService.log("MembershipChangeRequest", request.getId(),
                "approved".equals(target) ? "APPROVE" : "REJECT", "requested",
                Map.of("status", target, "reason", String.valueOf(cmd.getReason())), branchId);

        return toResponse(principal, request);
    }

    @Transactional
    public ChangeRequestResponse cancel(Long requestId, ChangeRequestDecisionCommand req) {
        TenantUserPrincipal principal = requirePrincipal();
        ChangeRequestDecisionCommand cmd = req != null ? req : new ChangeRequestDecisionCommand();

        MembershipChangeRequest request = loadInScope(principal, requestId);
        permissionEvaluator.requirePermission(principal, PERM_REQUEST,
                sellingBranchId(request.getMembership()));

        if ("cancelled".equals(request.getStatus())) {
            return toResponse(principal, request);
        }
        if ("applied".equals(request.getStatus())) {
            throw new StateConflictException("CHANGE_REQUEST_APPLIED",
                    "Yêu cầu đã được áp dụng, không huỷ được. Cần một yêu cầu đảo có phê duyệt.");
        }
        if (!List.of("requested", "approved").contains(request.getStatus())) {
            throw new StateConflictException("CHANGE_REQUEST_NOT_CANCELLABLE",
                    "Không huỷ được yêu cầu ở trạng thái " + request.getStatus());
        }
        VersionCheckHelper.assertNotStale(request.getUpdatedAt(), cmd.getExpectedVersion());

        String previous = request.getStatus();
        request.setStatus("cancelled");
        changeRequestRepository.save(request);

        auditService.log("MembershipChangeRequest", request.getId(), "CANCEL", previous,
                Map.of("status", "cancelled", "reason", String.valueOf(cmd.getReason())),
                sellingBranchId(request.getMembership()));

        return toResponse(principal, request);
    }

    // ═══════════════════════════════════════════════════════════════
    // Mapping
    // ═══════════════════════════════════════════════════════════════

    private ChangeRequestResponse toResponse(TenantUserPrincipal principal,
                                             MembershipChangeRequest request) {
        ChangeRequestResponse response = mapper.toResponse(request);
        enrichFromProposal(response, request);
        response.setAllowedActions(allowedActions(principal, request));
        response.setPreview(preview(principal, request));
        return response;
    }

    /** Reads back the fields that live inside {@code proposal} because they have no column. */
    private void enrichFromProposal(ChangeRequestResponse response,
                                    MembershipChangeRequest request) {
        if (request.getProposal() == null || request.getProposal().isBlank()) {
            return;
        }
        try {
            var node = objectMapper.readTree(request.getProposal());
            if (node.hasNonNull("oldParticipantId")) {
                response.setOldParticipantId(node.get("oldParticipantId").asText());
            }
            if (node.hasNonNull("targetProductVersionId")) {
                response.setTargetProductVersionId(node.get("targetProductVersionId").asText());
            }
        } catch (Exception e) {
            log.warn("Change request {} has an unreadable proposal payload", request.getId());
        }
    }

    private Map<String, EligibilityResponse.ActionAvailability> allowedActions(
            TenantUserPrincipal principal, MembershipChangeRequest request) {
        Long branchId = sellingBranchId(request.getMembership());
        boolean pending = "requested".equals(request.getStatus());
        boolean approved = "approved".equals(request.getStatus());
        boolean isRequester = request.getRequestedBy() != null
                && Objects.equals(request.getRequestedBy().getId(), principal.getUserId());

        boolean canApprove = permissionEvaluator.hasPermission(principal, PERM_APPROVE, branchId);
        boolean canApply = permissionEvaluator.hasPermission(principal, PERM_APPLY, branchId);
        boolean canRequest = permissionEvaluator.hasPermission(principal, PERM_REQUEST, branchId);

        return Map.of(
                "approve", availability(pending && canApprove && !isRequester,
                        !canApprove ? "NO_PERMISSION" : isRequester ? "SELF_APPROVAL_FORBIDDEN"
                                : "NOT_PENDING"),
                "reject", availability(pending && canApprove && !isRequester,
                        !canApprove ? "NO_PERMISSION" : isRequester ? "SELF_APPROVAL_FORBIDDEN"
                                : "NOT_PENDING"),
                "cancel", availability(canRequest && (pending || approved),
                        !canRequest ? "NO_PERMISSION" : "NOT_CANCELLABLE"),
                // Apply is HV10's; reported here so the FE can show the step, never performed.
                "apply", availability(false,
                        !canApply ? "NO_PERMISSION" : !approved ? "NOT_APPROVED" : "NOT_IMPLEMENTED"));
    }

    private static EligibilityResponse.ActionAvailability availability(boolean allowed, String reason) {
        return EligibilityResponse.ActionAvailability.builder()
                .allowed(allowed).reason(allowed ? null : reason).build();
    }

    /**
     * Before/after preview. Descriptive only — it reports what the request asks for next to
     * what is true now, and computes no financial outcome, because the formulas are P05 and
     * unresolved.
     */
    private ChangeRequestResponse.Preview preview(TenantUserPrincipal principal,
                                                  MembershipChangeRequest request) {
        Membership membership = request.getMembership();
        boolean canReadFinance = permissionEvaluator.hasPermission(
                principal, MembershipEligibilityService.PERM_FINANCE_READ,
                sellingBranchId(membership));

        var builder = ChangeRequestResponse.Preview.builder()
                .currentValidUntil(membership.getValidUntil())
                .proposedValidUntil(request.getProposedValidUntil())
                .currentProductName(Optional.ofNullable(membership.getOrderItem())
                        .map(OrderItem::getDescriptionSnapshot).orElse(null))
                .impactPolicyBlocked(Boolean.TRUE);

        if (!canReadFinance) {
            builder.financeMasked(Boolean.TRUE);
        }
        // priceDifference stays null either way: masked for one caller, and not yet
        // computable for any caller until P05 defines the formula.
        return builder.build();
    }

    // ═══════════════════════════════════════════════════════════════
    // Internal
    // ═══════════════════════════════════════════════════════════════

    private MembershipChangeRequest loadInScope(TenantUserPrincipal principal, Long requestId) {
        MembershipChangeRequest request = changeRequestRepository
                .findByTenantIdAndId(principal.getActiveTenantId(), requestId)
                .orElseThrow(() -> new ResourceNotFoundException("ChangeRequest", requestId));
        Long branchId = sellingBranchId(request.getMembership());
        if (!permissionEvaluator.hasPermission(principal, PERM_REQUEST, branchId)
                && !permissionEvaluator.hasPermission(principal, PERM_APPROVE, branchId)) {
            // Out of scope reads as not found, so the queue cannot be probed by id.
            throw new ResourceNotFoundException("ChangeRequest", requestId);
        }
        return request;
    }

    private Optional<Set<Long>> grantedBranches(TenantUserPrincipal principal, String permission) {
        var grants = permissionEvaluator.resolveEffectiveGrants(principal);
        boolean tenantWide = grants.stream().anyMatch(g -> g.permissionCode().equals(permission)
                && g.scopeLevel() == vn.vfl.crm.security.authorization.ScopeLevel.TENANT);
        if (tenantWide) {
            return Optional.empty();
        }
        Set<Long> branches = new LinkedHashSet<>();
        grants.stream()
                .filter(g -> g.permissionCode().equals(permission)
                        && g.scopeLevel() == vn.vfl.crm.security.authorization.ScopeLevel.BRANCH
                        && g.branchId() != null)
                .forEach(g -> branches.add(g.branchId()));
        return Optional.of(branches);
    }

    private static Long sellingBranchId(Membership membership) {
        return Optional.ofNullable(membership)
                .map(Membership::getOrderItem)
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

    /** Thin indirection so the static import stays readable in this class. */
    private static final class VersionCheckHelper {
        static void assertNotStale(OffsetDateTime actual, OffsetDateTime expected) {
            vn.vfl.crm.util.VersionCheck.assertNotStale(actual, expected);
        }
    }
}
