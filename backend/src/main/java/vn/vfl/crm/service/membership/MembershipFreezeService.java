package vn.vfl.crm.service.membership;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.membership.FreezeDecisionRequest;
import vn.vfl.crm.dto.membership.FreezeRequest;
import vn.vfl.crm.dto.membership.MembershipFreezeResponse;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipChange;
import vn.vfl.crm.entity.membership.MembershipFreeze;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.*;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.membership.freeze.FreezePolicy;
import vn.vfl.crm.service.membership.freeze.FreezePolicyProvider;
import vn.vfl.crm.util.VersionCheck;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Freeze (bảo lưu) with approval (BE-08).
 *
 * <h2>Submitting is not freezing</h2>
 * A submission creates a {@code requested} row and <strong>nothing else</strong>: no validity
 * extension, no right closed, no ledger entry. The package keeps working until an approved
 * freeze window actually opens. The pre-BE-08 implementation added the freeze duration to
 * {@code valid_until} the moment anyone asked, so a request that was never approved — or was
 * rejected — still lengthened the package.
 *
 * <h2>Effective time, not a status flag</h2>
 * Nothing here marks a package "frozen". Whether a freeze is in force at a given moment is
 * derived from {@code starts_at}/{@code ends_at} by
 * {@code MembershipEligibilityService}, so approving a freeze that starts next month does not
 * freeze the package today, and a late or failed status job cannot make the answer wrong.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class MembershipFreezeService {

    /** Contract codes are {@code MEMBERSHIP_FREEZE_REQUEST} / {@code _APPROVE}; unseeded (P06). */
    private static final String PERM_REQUEST = "MEMBER_MANAGE";
    private static final String PERM_APPROVE = "MEMBER_MANAGE";

    /** Statuses that still occupy the window; a rejected or cancelled freeze does not. */
    private static final List<String> LIVE_STATUSES = List.of("requested", "approved");

    private final MembershipFreezeRepository freezeRepository;
    private final MembershipRepository membershipRepository;
    private final MembershipChangeRepository membershipChangeRepository;
    private final UserRepository userRepository;
    private final FreezePolicyProvider freezePolicyProvider;
    private final PermissionEvaluator permissionEvaluator;
    private final AuditService auditService;
    private final MembershipDtoMapper mapper;

    // ═══════════════════════════════════════════════════════════════
    // Submit
    // ═══════════════════════════════════════════════════════════════

    @Transactional
    public MembershipFreezeResponse requestFreeze(Long membershipId, FreezeRequest req) {
        TenantUserPrincipal principal = requirePrincipal();
        Long tenantId = principal.getActiveTenantId();

        Membership membership = load(tenantId, membershipId);
        Long branchId = sellingBranchId(membership);
        permissionEvaluator.requirePermission(principal, PERM_REQUEST, branchId);

        if (!"active".equals(membership.getStatus())) {
            throw new StateConflictException("MEMBERSHIP_NOT_ACTIVE",
                    "Chỉ bảo lưu gói đang hoạt động. Trạng thái hiện tại: " + membership.getStatus());
        }

        validateWindow(req);

        // Replay: the same key returns the request it already created.
        if (req.getIdempotencyKey() != null && !req.getIdempotencyKey().isBlank()) {
            Optional<MembershipFreeze> existing = freezeRepository
                    .findByTenantIdAndMembershipIdAndIdempotencyReason(
                            tenantId, membershipId, idempotencyMarker(req.getIdempotencyKey()));
            if (existing.isPresent()) {
                return mapper.toResponse(existing.get());
            }
        }

        // Serialize submissions for this package so two concurrent requests cannot both pass
        // the overlap check and both land in the same window.
        freezeRepository.lockMembershipFreezes(0x46525A45, membershipId);

        if (freezeRepository.countOverlapping(tenantId, membershipId,
                req.getFreezeFrom(), req.getFreezeTo(), LIVE_STATUSES) > 0) {
            throw new StateConflictException("FREEZE_OVERLAP",
                    "Đã có yêu cầu bảo lưu khác trùng khoảng thời gian này");
        }

        // Count limit uses the SOLD snapshot — counting rows needs no policy decision.
        Integer maxCount = membership.getMaxFreezeCountSnapshot();
        if (maxCount != null) {
            long used = freezeRepository.countByTenantIdAndMembershipIdAndStatusIn(
                    tenantId, membershipId, LIVE_STATUSES);
            if (used >= maxCount) {
                throw new PolicyViolationException("FREEZE_COUNT_LIMIT_REACHED",
                        "Đã dùng hết số lần bảo lưu của gói (" + maxCount + ")");
            }
        }

        // NOTE: the DAYS limit is deliberately not checked here. Measuring the length of a
        // freeze needs P04's day-count rule, and guessing it (as Duration.toDays() did) gives
        // a different answer from a calendar count. P04's default is "submission accepted",
        // so the length is checked at approval, once the rule exists.

        Tenant tenant = new Tenant();
        tenant.setId(tenantId);
        User requestedBy = userRepository.getReferenceById(principal.getUserId());

        MembershipFreeze freeze = freezeRepository.save(MembershipFreeze.builder()
                .tenant(tenant)
                .membership(membership)
                .startsAt(req.getFreezeFrom())
                .endsAt(req.getFreezeTo())
                .requestedBy(requestedBy)
                .status("requested")
                .reason(withIdempotencyMarker(req.getReason(), req.getIdempotencyKey()))
                .build());

        // Deliberately NOTHING else: no validUntil change, no status change on the package.
        auditService.log("MembershipFreeze", freeze.getId(), "REQUEST_FREEZE", null,
                Map.of("membershipId", String.valueOf(membershipId),
                        "startsAt", String.valueOf(req.getFreezeFrom()),
                        "endsAt", String.valueOf(req.getFreezeTo())),
                branchId);

        return mapper.toResponse(freeze);
    }

    private void validateWindow(FreezeRequest req) {
        if (!req.getFreezeTo().isAfter(req.getFreezeFrom())) {
            // ck_membership_freezes_1: ends_at > starts_at.
            throw new FieldValidationException("freezeTo",
                    "Ngày kết thúc phải sau ngày bắt đầu");
        }
    }

    // ═══════════════════════════════════════════════════════════════
    // Read
    // ═══════════════════════════════════════════════════════════════

    @Transactional(readOnly = true)
    public List<MembershipFreezeResponse> list(Long membershipId) {
        TenantUserPrincipal principal = requirePrincipal();
        Long tenantId = principal.getActiveTenantId();
        Membership membership = load(tenantId, membershipId);
        permissionEvaluator.requirePermission(principal, PERM_REQUEST, sellingBranchId(membership));

        return freezeRepository.findByTenantIdAndMembershipId(tenantId, membershipId).stream()
                .map(mapper::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public MembershipFreezeResponse getById(Long freezeId) {
        TenantUserPrincipal principal = requirePrincipal();
        MembershipFreeze freeze = loadFreeze(principal, freezeId, PERM_REQUEST);
        return mapper.toResponse(freeze);
    }

    // ═══════════════════════════════════════════════════════════════
    // Decisions
    // ═══════════════════════════════════════════════════════════════

    @Transactional
    public MembershipFreezeResponse approve(Long freezeId, FreezeDecisionRequest req) {
        TenantUserPrincipal principal = requirePrincipal();
        FreezeDecisionRequest command = req != null ? req : new FreezeDecisionRequest();

        MembershipFreeze freeze = loadFreeze(principal, freezeId, PERM_APPROVE);
        Membership membership = freeze.getMembership();
        Long tenantId = principal.getActiveTenantId();

        // Repeated approval is a no-op that returns the same row, so a double click cannot
        // compensate the validity twice.
        if ("approved".equals(freeze.getStatus())) {
            return mapper.toResponse(freeze);
        }
        requireStatus(freeze, "requested", "Chỉ duyệt yêu cầu ở trạng thái requested");
        VersionCheck.assertNotStale(freeze.getUpdatedAt(), command.getExpectedVersion());

        FreezePolicy policy = freezePolicyProvider.forTenant(tenantId)
                .orElseThrow(() -> new PolicyViolationException("POLICY_NOT_CONFIGURED",
                        "Chưa duyệt được: chính sách bảo lưu P04 chưa được duyệt/cấu hình "
                                + "(số ngày tối đa, cách tính ngày, có cộng bù hạn hay không)."));

        long days = countDays(policy, freeze.getStartsAt(), freeze.getEndsAt());

        Integer maxDays = policy.maxDaysOverride() != null
                ? policy.maxDaysOverride() : membership.getMaxFreezeDaysSnapshot();
        if (maxDays != null && days > maxDays) {
            throw new PolicyViolationException("FREEZE_DAYS_LIMIT_EXCEEDED",
                    "Số ngày bảo lưu (" + days + ") vượt hạn mức " + maxDays);
        }

        if (!policy.allowFutureWindow() && freeze.getStartsAt().isAfter(OffsetDateTime.now())) {
            throw new PolicyViolationException("FUTURE_FREEZE_NOT_ALLOWED",
                    "Chính sách không cho phép bảo lưu bắt đầu trong tương lai");
        }

        User approver = userRepository.getReferenceById(principal.getUserId());
        freeze.setStatus("approved");
        freeze.setApprovedBy(approver);
        freeze.setApprovedAt(OffsetDateTime.now());
        freezeRepository.save(freeze);

        // Approving does NOT freeze the package now. A window that starts next month takes
        // effect next month, because "in force" is derived from starts_at/ends_at.
        if (policy.extendsValidity()) {
            compensateValidity(tenantId, principal, freeze, membership, days, command);
        }

        auditService.log("MembershipFreeze", freeze.getId(), "APPROVE_FREEZE", "requested",
                Map.of("status", "approved",
                        "days", String.valueOf(days),
                        "extendsValidity", String.valueOf(policy.extendsValidity()),
                        "reason", String.valueOf(command.getReason())),
                sellingBranchId(membership));

        return mapper.toResponse(freeze);
    }

    /**
     * Compensate the package's validity for an approved freeze.
     *
     * <p>Written as a {@code membership_changes} row of type {@code freeze_extension}, which
     * is the <strong>source</strong> of the extension. The DBML is explicit that days must not
     * be added both from the freeze and from a change; the unique index
     * {@code (tenant_id, freeze_id)} makes a second compensation for the same freeze
     * impossible, which is what stops a retried approval from extending twice.
     */
    private void compensateValidity(Long tenantId, TenantUserPrincipal principal,
                                    MembershipFreeze freeze, Membership membership,
                                    long days, FreezeDecisionRequest command) {
        if (days <= 0) {
            return;
        }
        if (membershipChangeRepository.existsByTenantIdAndFreezeId(tenantId, freeze.getId())) {
            log.debug("Freeze {} already compensated; skipping", freeze.getId());
            return;
        }
        OffsetDateTime oldValidUntil = membership.getValidUntil();
        if (oldValidUntil == null) {
            throw new StateConflictException("MEMBERSHIP_NO_VALIDITY",
                    "Gói chưa có hạn dùng nên không cộng bù được");
        }
        OffsetDateTime newValidUntil = oldValidUntil.plusDays(days);

        Tenant tenant = new Tenant();
        tenant.setId(tenantId);
        membershipChangeRepository.save(MembershipChange.builder()
                .tenant(tenant)
                .membership(membership)
                .changeType("freeze_extension")
                .freeze(freeze)
                .oldValidUntil(oldValidUntil)
                .newValidUntil(newValidUntil)
                .bonusDays((int) days)
                .bonusMonths(0)
                .reason("Cộng bù ngày bảo lưu #" + freeze.getId())
                .approvedBy(userRepository.getReferenceById(principal.getUserId()))
                .appliedAt(OffsetDateTime.now())
                .idempotencyKey(command.getIdempotencyKey() != null
                        ? command.getIdempotencyKey()
                        : "freeze-ext:" + freeze.getId())
                .build());

        membership.setValidUntil(newValidUntil);
        membershipRepository.save(membership);
    }

    @Transactional
    public MembershipFreezeResponse reject(Long freezeId, FreezeDecisionRequest req) {
        TenantUserPrincipal principal = requirePrincipal();
        FreezeDecisionRequest command = req != null ? req : new FreezeDecisionRequest();

        MembershipFreeze freeze = loadFreeze(principal, freezeId, PERM_APPROVE);
        if ("rejected".equals(freeze.getStatus())) {
            return mapper.toResponse(freeze);
        }
        requireStatus(freeze, "requested", "Chỉ từ chối yêu cầu ở trạng thái requested");
        VersionCheck.assertNotStale(freeze.getUpdatedAt(), command.getExpectedVersion());

        if (command.getReason() == null || command.getReason().isBlank()) {
            throw new FieldValidationException("reason", "Lý do là bắt buộc khi từ chối");
        }

        freeze.setStatus("rejected");
        freeze.setApprovedBy(userRepository.getReferenceById(principal.getUserId()));
        freeze.setApprovedAt(OffsetDateTime.now());
        freezeRepository.save(freeze);

        // A rejected request never had any effect, so there is nothing to undo — in
        // particular the package's validity is untouched.
        auditService.log("MembershipFreeze", freeze.getId(), "REJECT_FREEZE", "requested",
                Map.of("status", "rejected", "reason", command.getReason()),
                sellingBranchId(freeze.getMembership()));

        return mapper.toResponse(freeze);
    }

    /**
     * Cancel a freeze.
     *
     * <p>Cancelling a <strong>requested</strong> freeze is clean: nothing has happened yet.
     *
     * <p>Cancelling an <strong>approved</strong> one is a different act — the compensation has
     * already been applied and bookings may have been made around the window. Undoing that
     * needs a rule nobody has approved, so unless P04 says {@code reversalOnCancel}, this is
     * refused rather than guessed. Silently leaving the extra days while marking the freeze
     * cancelled would be worse: the package would keep time it is no longer owed.
     */
    @Transactional
    public MembershipFreezeResponse cancel(Long freezeId, FreezeDecisionRequest req) {
        TenantUserPrincipal principal = requirePrincipal();
        FreezeDecisionRequest command = req != null ? req : new FreezeDecisionRequest();

        MembershipFreeze freeze = loadFreeze(principal, freezeId, PERM_REQUEST);
        if ("cancelled".equals(freeze.getStatus())) {
            return mapper.toResponse(freeze);
        }
        VersionCheck.assertNotStale(freeze.getUpdatedAt(), command.getExpectedVersion());

        String previous = freeze.getStatus();
        if ("approved".equals(previous)) {
            permissionEvaluator.requirePermission(principal, PERM_APPROVE,
                    sellingBranchId(freeze.getMembership()));

            FreezePolicy policy = freezePolicyProvider
                    .forTenant(principal.getActiveTenantId()).orElse(null);
            boolean compensated = membershipChangeRepository.existsByTenantIdAndFreezeId(
                    principal.getActiveTenantId(), freeze.getId());

            if (compensated && (policy == null || !policy.reversalOnCancel())) {
                throw new PolicyViolationException("POLICY_NOT_CONFIGURED",
                        "Bảo lưu đã duyệt và đã cộng bù hạn. Chưa có quy tắc được duyệt để đảo "
                                + "tác động này (P04), nên không huỷ tự động. Cần điều chỉnh có "
                                + "phê duyệt qua membership change.");
            }
        } else if (!"requested".equals(previous)) {
            throw new StateConflictException("FREEZE_NOT_CANCELLABLE",
                    "Không huỷ được yêu cầu ở trạng thái " + previous);
        }

        freeze.setStatus("cancelled");
        freezeRepository.save(freeze);

        auditService.log("MembershipFreeze", freeze.getId(), "CANCEL_FREEZE", previous,
                Map.of("status", "cancelled", "reason", String.valueOf(command.getReason())),
                sellingBranchId(freeze.getMembership()));

        return mapper.toResponse(freeze);
    }

    // ═══════════════════════════════════════════════════════════════
    // Internal
    // ═══════════════════════════════════════════════════════════════

    /**
     * Length of the freeze window under the configured rule. Never guessed: the two rules give
     * different answers for the same window, and which one the club sells is a P04 decision.
     */
    static long countDays(FreezePolicy policy, OffsetDateTime from, OffsetDateTime to) {
        return switch (policy.dayCountRule()) {
            case TWENTY_FOUR_HOUR_BLOCKS -> Duration.between(from, to).toDays();
            case CALENDAR_DAYS -> ChronoUnit.DAYS.between(
                    from.toLocalDate(), to.toLocalDate().plusDays(1));
        };
    }

    private MembershipFreeze loadFreeze(TenantUserPrincipal principal, Long freezeId,
                                        String permission) {
        Long tenantId = principal.getActiveTenantId();
        MembershipFreeze freeze = freezeRepository.findByTenantIdAndId(tenantId, freezeId)
                .orElseThrow(() -> new ResourceNotFoundException("MembershipFreeze", freezeId));
        Long branchId = sellingBranchId(freeze.getMembership());
        if (!permissionEvaluator.hasPermission(principal, permission, branchId)) {
            // Out of scope reads as not found, so the endpoint does not confirm it exists.
            throw new ResourceNotFoundException("MembershipFreeze", freezeId);
        }
        return freeze;
    }

    private Membership load(Long tenantId, Long membershipId) {
        return membershipRepository.findByTenantIdAndId(tenantId, membershipId)
                .orElseThrow(() -> new ResourceNotFoundException("Membership", membershipId));
    }

    private static void requireStatus(MembershipFreeze freeze, String expected, String message) {
        if (!expected.equals(freeze.getStatus())) {
            throw new StateConflictException("FREEZE_WRONG_STATE",
                    message + ". Hiện tại: " + freeze.getStatus());
        }
    }

    /**
     * {@code membership_freezes} has no idempotency_key column in the v2 schema, so the key is
     * carried in the reason text as a marker. See the BE-08 handoff — a real column needs a
     * migration, and the migration runner is not wired.
     */
    private static String idempotencyMarker(String key) {
        return "[key:" + key + "]";
    }

    private static String withIdempotencyMarker(String reason, String key) {
        return (key == null || key.isBlank()) ? reason : reason + " " + idempotencyMarker(key);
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
}
