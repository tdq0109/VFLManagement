package vn.vfl.crm.service.access;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.access.AccessVisitResponse;
import vn.vfl.crm.dto.access.CheckInRequest;
import vn.vfl.crm.dto.access.CheckInResponse;
import vn.vfl.crm.entity.access.AccessAttempt;
import vn.vfl.crm.entity.access.AccessToken;
import vn.vfl.crm.entity.access.AccessVisit;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipEntitlement;
import vn.vfl.crm.entity.membership.MembershipParticipant;
import vn.vfl.crm.entity.membership.UsageLedger;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.ResourceNotFoundException;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.access.policy.AccessPolicy;
import vn.vfl.crm.service.access.policy.AccessPolicyProvider;
import vn.vfl.crm.service.access.policy.AccessReasonCode;
import vn.vfl.crm.service.membership.eligibility.ConditionCode;
import vn.vfl.crm.service.membership.eligibility.EligibilityContext;
import vn.vfl.crm.service.membership.eligibility.MembershipEligibilityService;

import java.time.OffsetDateTime;
import java.util.*;

/**
 * Check-in and check-out at the gate (BE-11).
 *
 * <h2>What changed and why it mattered</h2>
 * The pre-BE-11 implementation could not have worked against the real schema: it set
 * {@code entitlement} to {@code null} on every visit while {@code access_visits.entitlement_id}
 * is {@code NOT NULL}, so every check-in would have failed on insert. It also minted a fresh
 * {@code UUID} as the idempotency key per call, so a double-fired scan created two visits; it
 * deducted nothing from the ledger; and it judged entry on {@code membership.status} plus the
 * validity window alone — no branch, no freeze, no participant, no quota, no member status.
 *
 * <h2>Eligibility is not re-derived here</h2>
 * The decision comes from {@link MembershipEligibilityService} (BE-06), the same evaluator
 * activation uses, in {@link EligibilityContext#ACCESS}. This service adds only what is
 * specific to a scan: the token, choosing which package pays, the deduction, and the visit.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CheckInService {

    /** Operating the gate. Seeded today. */
    /** SRS v1.0 CHK-01 (GĐ 1). Ai giữ mã cũ ACCESS_CHECKIN vẫn được tính — xem MaQuyenSrs. */
    public static final String PERM_CHECKIN = "CHECKIN_PERFORM";
    /** Reading who is inside. Separate from operating the gate. */
    public static final String PERM_READ = "CHECKIN_PERFORM";

    private final AccessTokenRepository tokenRepository;
    private final AccessVisitRepository visitRepository;
    private final AccessAttemptRepository attemptRepository;
    private final MembershipParticipantRepository participantRepository;
    private final MembershipEntitlementRepository entitlementRepository;
    private final MembershipBranchAccessRepository branchAccessRepository;
    private final UsageLedgerRepository usageLedgerRepository;
    private final MembershipEligibilityService eligibilityService;
    private final AccessPolicyProvider accessPolicyProvider;
    private final PermissionEvaluator permissionEvaluator;
    private final AccessDtoMapper mapper;

    // ═══════════════════════════════════════════════════════════════
    // Check-in
    // ═══════════════════════════════════════════════════════════════

    @Transactional
    public CheckInResponse checkIn(CheckInRequest req) {
        TenantUserPrincipal principal = requirePrincipal();
        Long tenantId = principal.getActiveTenantId();
        permissionEvaluator.requirePermission(principal, PERM_CHECKIN, req.getBranchId());

        OffsetDateTime now = OffsetDateTime.now();
        Context ctx = new Context(tenantId, principal, req, now);

        // Replay first: an identical scan must resolve to the visit it already created, before
        // anything is re-evaluated or re-deducted.
        if (hasKey(req)) {
            Optional<AccessVisit> existing = visitRepository
                    .findByTenantIdAndIdempotencyKey(tenantId, req.getIdempotencyKey());
            if (existing.isPresent()) {
                AccessVisit visit = existing.get();
                log.debug("Check-in replay for key {} -> visit {}",
                        req.getIdempotencyKey(), visit.getId());
                return allowed(visit, visit.getParticipant(), null, true);
            }
        }

        AccessPolicy policy = accessPolicyProvider.forTenant(tenantId).orElse(null);
        if (policy == null) {
            // P08's registered default is "deny check-in; return reason".
            return deny(ctx, null, null, AccessReasonCode.POLICY_NOT_CONFIGURED,
                    "Chưa cấu hình chính sách ra vào (P08): chọn gói, trừ lượt, tái nhập, công nợ");
        }

        // ── Token ───────────────────────────────────────────────────
        AccessToken token = tokenRepository
                .findByTenantIdAndTokenHash(tenantId, AccessTokenService.hashToken(req.getTokenValue()))
                .orElse(null);
        if (token == null) {
            return deny(ctx, null, null, AccessReasonCode.INVALID_TOKEN, "Mã không hợp lệ");
        }
        if (token.getRevokedAt() != null) {
            return deny(ctx, token.getParticipant(), token,
                    AccessReasonCode.TOKEN_REVOKED, "Mã đã bị thu hồi");
        }
        if (token.getExpiresAt() != null && !now.isBefore(token.getExpiresAt())) {
            return deny(ctx, token.getParticipant(), token,
                    AccessReasonCode.TOKEN_EXPIRED, "Mã đã hết hạn");
        }

        MembershipParticipant participant = token.getParticipant();
        if (participant == null) {
            return deny(ctx, null, token, AccessReasonCode.PARTICIPANT_INVALID,
                    "Mã không gắn với người dùng nào");
        }

        // ── Already inside ──────────────────────────────────────────
        Optional<AccessVisit> open = visitRepository
                .findOpenForParticipant(tenantId, participant.getId());
        if (open.isPresent()) {
            switch (policy.reEntry()) {
                case BLOCK_WHILE_OPEN -> {
                    return deny(ctx, participant, token, AccessReasonCode.ALREADY_INSIDE,
                            "Đang có lượt vào chưa check-out");
                }
                case AUTO_CLOSE_PREVIOUS -> {
                    AccessVisit previous = open.get();
                    previous.setCheckedOutAt(now);
                    previous.setCheckoutSource("auto");
                    visitRepository.save(previous);
                }
                case FREE_SAME_DAY -> {
                    // Already inside today: return the open visit rather than deducting again.
                    return allowed(open.get(), participant, null, true);
                }
            }
        }

        // ── Which package pays ──────────────────────────────────────
        Selection selection = selectEntitlement(ctx, participant, policy);
        if (selection.denial() != null) {
            return selection.denial();
        }
        MembershipEntitlement entitlement = selection.entitlement();
        Membership membership = entitlement.getMembership();

        // ── Shared eligibility ──────────────────────────────────────
        var eligibility = eligibilityService.evaluate(principal, membership,
                EligibilityContext.ACCESS,
                new MembershipEligibilityService.UsageRequest(
                        participant.getId(), req.getBranchId(), entitlement.getId(), now));

        List<String> failed = new ArrayList<>(eligibility.failedCodes());
        // P08 answers the debt question; the evaluator reports it as policy-blocked because it
        // cannot know. Having read the policy here, this service can settle it.
        if (!policy.debtBlocksAccess()) {
            failed.remove(ConditionCode.NO_DEBT_BLOCK);
        }
        if (!failed.isEmpty()) {
            String code = mapEligibilityFailure(failed.get(0));
            return deny(ctx, participant, token, code, describe(failed));
        }

        // ── Deduct, visit, attempt — all in this one transaction ────
        Integer unitsDeducted = null;
        if (policy.deductOnCheckIn() && !Boolean.TRUE.equals(entitlement.getIsUnlimited())) {
            unitsDeducted = entitlement.getUnitsPerUse() != null ? entitlement.getUnitsPerUse() : 1;
        }

        AccessVisit visit = visitRepository.save(AccessVisit.builder()
                .tenant(tenantRef(tenantId))
                .branch(branchRef(req.getBranchId()))
                .participant(participant)
                .customer(participant.getCustomer())
                .entitlement(entitlement)
                .token(token)
                .checkedInAt(now)
                .checkinBy(userRef(principal.getUserId()))
                // From the request. (tenant_id, idempotency_key) is unique on access_visits, so
                // two concurrent scans of the same key collide instead of both creating a visit.
                .idempotencyKey(visitKey(req, participant, now))
                .unitsDeducted(unitsDeducted != null ? unitsDeducted : 0)
                .build());

        if (unitsDeducted != null && unitsDeducted > 0) {
            // ck_usage_ledger_3: a 'consume' entry must have a negative delta.
            usageLedgerRepository.save(UsageLedger.builder()
                    .tenant(tenantRef(tenantId))
                    .entitlement(entitlement)
                    .entryType("consume")
                    .deltaUnits(-unitsDeducted)
                    .accessVisitId(visit.getId())
                    .occurredAt(now)
                    .createdBy(userRef(principal.getUserId()))
                    .reason("Check-in tại chi nhánh " + req.getBranchId())
                    .idempotencyKey("visit-consume:" + visit.getId())
                    .build());
        }

        recordAttempt(ctx, participant, token, visit, "allowed", null);
        return allowed(visit, participant, unitsDeducted, false);
    }

    // ═══════════════════════════════════════════════════════════════
    // Entitlement selection
    // ═══════════════════════════════════════════════════════════════

    private record Selection(MembershipEntitlement entitlement, CheckInResponse denial) {}

    /**
     * Which entitlement pays for this visit.
     *
     * <p>The pre-BE-11 code wrote {@code null} here. A real one has to be chosen, and when a
     * member holds several usable packages the choice spends someone's units — so the rule is
     * P08's, not this method's.
     */
    private Selection selectEntitlement(Context ctx, MembershipParticipant participant,
                                        AccessPolicy policy) {
        List<MembershipEntitlement> candidates =
                entitlementRepository.findUsableForParticipant(ctx.tenantId(), participant.getId(),
                        List.of("access"), ctx.now());

        if (ctx.req().getMembershipId() != null) {
            // Operator named a package explicitly.
            Optional<MembershipEntitlement> chosen = candidates.stream()
                    .filter(e -> e.getMembership().getId().equals(ctx.req().getMembershipId()))
                    .findFirst();
            if (chosen.isEmpty()) {
                return new Selection(null, deny(ctx, participant, null,
                        AccessReasonCode.NO_ENTITLEMENT,
                        "Gói được chỉ định không dùng được cho lượt vào này"));
            }
            return new Selection(chosen.get(), null);
        }

        if (candidates.isEmpty()) {
            return new Selection(null, deny(ctx, participant, null,
                    AccessReasonCode.NO_ENTITLEMENT, "Không có quyền lợi ra vào khả dụng"));
        }
        if (candidates.size() == 1) {
            return new Selection(candidates.get(0), null);
        }

        return switch (policy.entitlementSelection()) {
            case EARLIEST_EXPIRY -> {
                // Spend what would expire first, so nothing is wasted.
                MembershipEntitlement chosen = candidates.stream()
                        .min(Comparator.comparing(
                                e -> e.getMembership().getValidUntil(),
                                Comparator.nullsLast(Comparator.naturalOrder())))
                        .orElseThrow();
                yield new Selection(chosen, null);
            }
            case REQUIRE_EXPLICIT -> {
                CheckInResponse denial = deny(ctx, participant, null,
                        AccessReasonCode.MULTIPLE_PACKAGES,
                        "Hội viên có nhiều gói dùng được; cần chọn gói");
                denial.setCandidateMembershipIds(candidates.stream()
                        .map(e -> String.valueOf(e.getMembership().getId()))
                        .distinct().toList());
                yield new Selection(null, denial);
            }
        };
    }

    private static String mapEligibilityFailure(String conditionCode) {
        return switch (conditionCode) {
            case ConditionCode.PACKAGE_ACTIVE -> AccessReasonCode.MEMBERSHIP_NOT_ACTIVE;
            case ConditionCode.WITHIN_VALIDITY -> AccessReasonCode.EXPIRED;
            case ConditionCode.PARTICIPANT_VALID -> AccessReasonCode.PARTICIPANT_INVALID;
            case ConditionCode.BRANCH_ALLOWED -> AccessReasonCode.WRONG_BRANCH;
            case ConditionCode.NOT_FROZEN -> AccessReasonCode.FROZEN;
            case ConditionCode.QUOTA_AVAILABLE -> AccessReasonCode.EXHAUSTED;
            case ConditionCode.MEMBER_ACTIVE -> AccessReasonCode.MEMBER_BLOCKED;
            case ConditionCode.NO_DEBT_BLOCK -> AccessReasonCode.DEBT;
            default -> conditionCode;
        };
    }

    private static String describe(List<String> failedCodes) {
        return "Không đủ điều kiện vào: " + String.join(", ", failedCodes);
    }

    // ═══════════════════════════════════════════════════════════════
    // Check-out
    // ═══════════════════════════════════════════════════════════════

    /**
     * Close a visit.
     *
     * <p>Repeating it keeps the <strong>first</strong> checkout time and deducts nothing more:
     * the time someone left is a fact, and a second scan at the door does not change it. The
     * pre-BE-11 version overwrote it on every call.
     */
    @Transactional
    public AccessVisitResponse checkOut(Long visitId) {
        TenantUserPrincipal principal = requirePrincipal();
        Long tenantId = principal.getActiveTenantId();

        AccessVisit visit = visitRepository.findByTenantIdAndId(tenantId, visitId)
                .orElseThrow(() -> new ResourceNotFoundException("AccessVisit", visitId));
        permissionEvaluator.requirePermission(principal, PERM_CHECKIN,
                visit.getBranch() != null ? visit.getBranch().getId() : null);

        if (visit.getCheckedOutAt() != null) {
            log.debug("Check-out replay for visit {}: already closed at {}",
                    visitId, visit.getCheckedOutAt());
            return mapper.toResponse(visit);
        }

        OffsetDateTime now = OffsetDateTime.now();
        // ck_access_visits_1: checked_out_at >= checked_in_at.
        visit.setCheckedOutAt(now.isBefore(visit.getCheckedInAt()) ? visit.getCheckedInAt() : now);
        visit.setCheckoutBy(userRef(principal.getUserId()));
        visit.setCheckoutSource("manual");
        visitRepository.save(visit);

        // Checking out consumes nothing: the unit, if any, was taken on the way in.
        return mapper.toResponse(visit);
    }

    // ═══════════════════════════════════════════════════════════════
    // Reads
    // ═══════════════════════════════════════════════════════════════

    @Transactional(readOnly = true)
    public Page<AccessVisitResponse> activeVisits(Long branchId, Pageable pageable) {
        TenantUserPrincipal principal = requirePrincipal();
        permissionEvaluator.requirePermission(principal, PERM_READ, branchId);
        return visitRepository
                .findOpenByBranch(principal.getActiveTenantId(), branchId, pageable)
                .map(mapper::toResponse);
    }

    /** Visit history for one member, newest first. Paginated: history is unbounded. */
    @Transactional(readOnly = true)
    public Page<AccessVisitResponse> historyForMember(Long memberId, Pageable pageable) {
        TenantUserPrincipal principal = requirePrincipal();
        Long tenantId = principal.getActiveTenantId();
        Page<AccessVisit> visits =
                visitRepository.findHistoryForMember(tenantId, memberId, pageable);
        // Scope is checked per visit's branch rather than once for the member, because a
        // member can have visited clubs this caller may not see.
        visits.getContent().forEach(v -> permissionEvaluator.requirePermission(
                principal, PERM_READ, v.getBranch() != null ? v.getBranch().getId() : null));
        return visits.map(mapper::toResponse);
    }

    // ═══════════════════════════════════════════════════════════════
    // Internal
    // ═══════════════════════════════════════════════════════════════

    private record Context(Long tenantId, TenantUserPrincipal principal,
                           CheckInRequest req, OffsetDateTime now) {}

    /**
     * Record the refusal and return it.
     *
     * <p>A denied scan writes an {@code access_attempts} row and <strong>no visit</strong> —
     * the schema note is explicit that a refused attempt must not create a training visit.
     * The raw token never reaches the attempt row or the log.
     */
    private CheckInResponse deny(Context ctx, MembershipParticipant participant,
                                 AccessToken token, String reasonCode, String reason) {
        recordAttempt(ctx, participant, token, null, "denied", reasonCode);
        log.debug("Check-in denied at branch {}: {}", ctx.req().getBranchId(), reasonCode);
        return CheckInResponse.builder()
                .allowed(false)
                .reasonCode(reasonCode)
                .reason(reason)
                .participantId(participant != null ? String.valueOf(participant.getId()) : null)
                .build();
    }

    private void recordAttempt(Context ctx, MembershipParticipant participant, AccessToken token,
                               AccessVisit visit, String result, String reasonCode) {
        attemptRepository.save(AccessAttempt.builder()
                .tenant(tenantRef(ctx.tenantId()))
                .branch(branchRef(ctx.req().getBranchId()))
                .participant(participant)
                .token(token)
                .accessVisit(visit)
                .attemptedAt(ctx.now())
                .result(result)
                .reasonCode(reasonCode)
                // deviceCode identifies the reader, not the credential — safe to store.
                .deviceCode(ctx.req().getDeviceCode())
                .operatorUser(userRef(ctx.principal().getUserId()))
                .build());
    }

    private CheckInResponse allowed(AccessVisit visit, MembershipParticipant participant,
                                    Integer unitsDeducted, boolean replay) {
        Membership membership = visit.getEntitlement() != null
                ? visit.getEntitlement().getMembership() : null;
        return CheckInResponse.builder()
                .allowed(true)
                .visitId(String.valueOf(visit.getId()))
                .participantId(participant != null ? String.valueOf(participant.getId()) : null)
                .membershipId(membership != null ? String.valueOf(membership.getId()) : null)
                .membershipNo(membership != null ? membership.getMembershipNo() : null)
                .checkedInAt(visit.getCheckedInAt())
                .unitsDeducted(unitsDeducted)
                .replay(replay ? Boolean.TRUE : null)
                .build();
    }

    private static boolean hasKey(CheckInRequest req) {
        return req.getIdempotencyKey() != null && !req.getIdempotencyKey().isBlank();
    }

    /**
     * The visit's idempotency key. Uses the client's when supplied; otherwise derives a
     * deterministic one from participant, branch and minute, so a double-fired scan from a
     * reader that sends no key still collides instead of creating two visits.
     */
    private static String visitKey(CheckInRequest req, MembershipParticipant participant,
                                   OffsetDateTime now) {
        if (hasKey(req)) {
            return req.getIdempotencyKey();
        }
        return "checkin:%d:%d:%s".formatted(participant.getId(), req.getBranchId(),
                now.truncatedTo(java.time.temporal.ChronoUnit.MINUTES));
    }

    private static Tenant tenantRef(Long tenantId) {
        Tenant tenant = new Tenant();
        tenant.setId(tenantId);
        return tenant;
    }

    private static Branch branchRef(Long branchId) {
        Branch branch = new Branch();
        branch.setId(branchId);
        return branch;
    }

    private static User userRef(Long userId) {
        User user = new User();
        user.setId(userId);
        return user;
    }

    private static TenantUserPrincipal requirePrincipal() {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        if (principal == null) {
            throw new IllegalStateException("No authenticated principal in context");
        }
        return principal;
    }
}
