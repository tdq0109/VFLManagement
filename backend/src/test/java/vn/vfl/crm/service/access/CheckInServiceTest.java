package vn.vfl.crm.service.access;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.access.CheckInRequest;
import vn.vfl.crm.dto.access.CheckInResponse;
import vn.vfl.crm.dto.membership.EligibilityResponse;
import vn.vfl.crm.entity.access.AccessAttempt;
import vn.vfl.crm.entity.access.AccessToken;
import vn.vfl.crm.entity.access.AccessVisit;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.membership.*;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.InsufficientScopeException;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.access.policy.AccessPolicy;
import vn.vfl.crm.service.access.policy.AccessPolicyProvider;
import vn.vfl.crm.service.access.policy.AccessReasonCode;
import vn.vfl.crm.service.membership.eligibility.ConditionCode;
import vn.vfl.crm.service.membership.eligibility.MembershipEligibilityService;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

/**
 * BE-11: check-in and check-out.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CheckInServiceTest {

    private static final Long TENANT = 1L;
    private static final Long BRANCH = 7L;
    private static final Long MEMBERSHIP = 1001L;
    private static final Long PARTICIPANT = 2001L;
    private static final Long ENTITLEMENT = 3001L;
    private static final Long VISIT = 5001L;
    private static final String TOKEN_VALUE = "qr-secret-abc123";

    @Mock private AccessTokenRepository tokenRepository;
    @Mock private AccessVisitRepository visitRepository;
    @Mock private AccessAttemptRepository attemptRepository;
    @Mock private MembershipParticipantRepository participantRepository;
    @Mock private MembershipEntitlementRepository entitlementRepository;
    @Mock private MembershipBranchAccessRepository branchAccessRepository;
    @Mock private UsageLedgerRepository usageLedgerRepository;
    @Mock private MembershipEligibilityService eligibilityService;
    @Mock private AccessPolicyProvider accessPolicyProvider;
    @Mock private PermissionEvaluator permissionEvaluator;

    private CheckInService service;

    @BeforeEach
    void setUp() {
        service = new CheckInService(tokenRepository, visitRepository, attemptRepository,
                participantRepository, entitlementRepository, branchAccessRepository,
                usageLedgerRepository, eligibilityService, accessPolicyProvider,
                permissionEvaluator, new AccessDtoMapper());

        TenantUserPrincipal principal = new TenantUserPrincipal(77L, "le-tan@vfl.vn", "x", true,
                List.of(new TenantUserPrincipal.TenantInfo(TENANT, "VFL", "VFL")),
                TENANT, "VFL", Set.of("STAFF"), Set.of(), Map.of(BRANCH, Set.of("STAFF")));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));

        given(tokenRepository.findByTenantIdAndTokenHash(anyLong(), anyString()))
                .willReturn(Optional.of(token(null, null)));
        given(visitRepository.findByTenantIdAndIdempotencyKey(anyLong(), anyString()))
                .willReturn(Optional.empty());
        given(visitRepository.findOpenForParticipant(anyLong(), anyLong()))
                .willReturn(Optional.empty());
        given(entitlementRepository.findUsableForParticipant(anyLong(), anyLong(), any(), any()))
                .willReturn(List.of(entitlement(ENTITLEMENT, false, 1)));
        given(visitRepository.save(any(AccessVisit.class))).willAnswer(i -> {
            AccessVisit v = i.getArgument(0);
            if (v.getId() == null) {
                v.setId(VISIT);
            }
            return v;
        });
        eligibilityAllOk();
        policy(AccessPolicy.EntitlementSelection.EARLIEST_EXPIRY, false,
                AccessPolicy.ReEntryRule.BLOCK_WHILE_OPEN, false);
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    // ── fixtures ────────────────────────────────────────────────────────

    private Tenant tenant() {
        Tenant t = new Tenant();
        t.setId(TENANT);
        return t;
    }

    private Membership membership() {
        return Membership.builder().id(MEMBERSHIP).tenant(tenant())
                .membershipNo("MEM-001042").status("active")
                .validFrom(OffsetDateTime.now().minusMonths(1))
                .validUntil(OffsetDateTime.now().plusMonths(6)).build();
    }

    private MembershipParticipant participant() {
        return MembershipParticipant.builder().id(PARTICIPANT).tenant(tenant())
                .membership(membership())
                .customer(Customer.builder().id(900L).fullName("Nguyen Van A").build())
                .isBearer(false).validFrom(OffsetDateTime.now().minusMonths(1)).build();
    }

    private AccessToken token(OffsetDateTime revokedAt, OffsetDateTime expiresAt) {
        return AccessToken.builder().id(4001L).tenant(tenant())
                .participant(participant()).tokenType("qr")
                .tokenHash(AccessTokenService.hashToken(TOKEN_VALUE))
                .issuedAt(OffsetDateTime.now().minusMonths(1))
                .revokedAt(revokedAt).expiresAt(expiresAt).build();
    }

    private MembershipEntitlement entitlement(Long id, boolean unlimited, int unitsPerUse) {
        return MembershipEntitlement.builder().id(id).tenant(tenant())
                .membership(membership()).usageKind("access")
                .isUnlimited(unlimited).unitsPerUse(unitsPerUse).build();
    }

    private void policy(AccessPolicy.EntitlementSelection selection, boolean deduct,
                        AccessPolicy.ReEntryRule reEntry, boolean debtBlocks) {
        given(accessPolicyProvider.forTenant(TENANT)).willReturn(Optional.of(
                new AccessPolicy(selection, deduct, reEntry, debtBlocks)));
    }

    private void eligibilityAllOk() {
        given(eligibilityService.evaluate(any(), any(), any(), any()))
                .willReturn(new MembershipEligibilityService.EligibilityResult(true, List.of()));
    }

    private void eligibilityFails(String... codes) {
        List<EligibilityResponse.Condition> conditions = Arrays.stream(codes)
                .map(c -> EligibilityResponse.Condition.builder().code(c).met(false).detail("x").build())
                .toList();
        given(eligibilityService.evaluate(any(), any(), any(), any()))
                .willReturn(new MembershipEligibilityService.EligibilityResult(false, conditions));
    }

    private CheckInRequest request() {
        return CheckInRequest.builder().tokenValue(TOKEN_VALUE).branchId(BRANCH)
                .deviceCode("GATE-1").idempotencyKey("checkin:GATE-1:scan-1").build();
    }

    private AccessAttempt capturedAttempt() {
        ArgumentCaptor<AccessAttempt> captor = ArgumentCaptor.forClass(AccessAttempt.class);
        verify(attemptRepository).save(captor.capture());
        return captor.getValue();
    }

    // ═══════════════════════════════════════════════════════════════════
    // Policy gate
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("check-in is denied while P08 is unconfigured, with a reason")
    void unconfiguredPolicyDenies() {
        given(accessPolicyProvider.forTenant(TENANT)).willReturn(Optional.empty());

        CheckInResponse response = service.checkIn(request());

        assertThat(response.isAllowed()).isFalse();
        assertThat(response.getReasonCode()).isEqualTo(AccessReasonCode.POLICY_NOT_CONFIGURED);
        verify(visitRepository, never()).save(any());
    }

    @Test
    @DisplayName("operating the gate needs permission at that branch")
    void permissionRequiredAtBranch() {
        org.mockito.BDDMockito.willThrow(
                        new InsufficientScopeException(CheckInService.PERM_CHECKIN, BRANCH))
                .given(permissionEvaluator)
                .requirePermission(any(), eq(CheckInService.PERM_CHECKIN), eq(BRANCH));

        assertThatThrownBy(() -> service.checkIn(request()))
                .isInstanceOf(InsufficientScopeException.class);
        verify(visitRepository, never()).save(any());
    }

    // ═══════════════════════════════════════════════════════════════════
    // Token
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("an unknown token is denied and the raw value is never stored")
    void invalidTokenDenied() {
        given(tokenRepository.findByTenantIdAndTokenHash(anyLong(), anyString()))
                .willReturn(Optional.empty());

        CheckInResponse response = service.checkIn(request());

        assertThat(response.getReasonCode()).isEqualTo(AccessReasonCode.INVALID_TOKEN);
        AccessAttempt attempt = capturedAttempt();
        assertThat(attempt.getResult()).isEqualTo("denied");
        // The credential itself must not reach the attempt row.
        assertThat(attempt.getDeviceCode()).isEqualTo("GATE-1");
        assertThat(String.valueOf(attempt.getDeviceCode())).doesNotContain(TOKEN_VALUE);
        assertThat(response.getReason()).doesNotContain(TOKEN_VALUE);
    }

    @Test
    @DisplayName("a revoked token is denied — a transferred-away card stops working")
    void revokedTokenDenied() {
        given(tokenRepository.findByTenantIdAndTokenHash(anyLong(), anyString()))
                .willReturn(Optional.of(token(OffsetDateTime.now().minusDays(1), null)));

        CheckInResponse response = service.checkIn(request());

        assertThat(response.getReasonCode()).isEqualTo(AccessReasonCode.TOKEN_REVOKED);
        verify(visitRepository, never()).save(any());
    }

    @Test
    @DisplayName("an expired token is denied")
    void expiredTokenDenied() {
        given(tokenRepository.findByTenantIdAndTokenHash(anyLong(), anyString()))
                .willReturn(Optional.of(token(null, OffsetDateTime.now().minusMinutes(1))));

        assertThat(service.checkIn(request()).getReasonCode())
                .isEqualTo(AccessReasonCode.TOKEN_EXPIRED);
    }

    // ═══════════════════════════════════════════════════════════════════
    // Eligibility is not just membership.active
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("each eligibility failure maps to its own reason code for the reception screen")
    void eligibilityFailuresMapToReasonCodes() {
        record Case(String condition, String expected) {}
        List<Case> cases = List.of(
                new Case(ConditionCode.WITHIN_VALIDITY, AccessReasonCode.EXPIRED),
                new Case(ConditionCode.BRANCH_ALLOWED, AccessReasonCode.WRONG_BRANCH),
                new Case(ConditionCode.NOT_FROZEN, AccessReasonCode.FROZEN),
                new Case(ConditionCode.QUOTA_AVAILABLE, AccessReasonCode.EXHAUSTED),
                new Case(ConditionCode.MEMBER_ACTIVE, AccessReasonCode.MEMBER_BLOCKED),
                new Case(ConditionCode.PARTICIPANT_VALID, AccessReasonCode.PARTICIPANT_INVALID),
                new Case(ConditionCode.PACKAGE_ACTIVE, AccessReasonCode.MEMBERSHIP_NOT_ACTIVE));

        for (Case c : cases) {
            reset(visitRepository, attemptRepository);
            given(visitRepository.findByTenantIdAndIdempotencyKey(anyLong(), anyString()))
                    .willReturn(Optional.empty());
            given(visitRepository.findOpenForParticipant(anyLong(), anyLong()))
                    .willReturn(Optional.empty());
            eligibilityFails(c.condition());

            CheckInResponse response = service.checkIn(request());

            assertThat(response.isAllowed()).as(c.condition()).isFalse();
            assertThat(response.getReasonCode()).as(c.condition()).isEqualTo(c.expected());
            verify(visitRepository, never()).save(any());
        }
    }

    @Test
    @DisplayName("debt only blocks when policy says it does")
    void debtBlocksOnlyWhenPolicySaysSo() {
        eligibilityFails(ConditionCode.NO_DEBT_BLOCK);

        // Policy says debt does not block: the evaluator's policy-blocked debt condition is
        // settled here and entry proceeds.
        policy(AccessPolicy.EntitlementSelection.EARLIEST_EXPIRY, false,
                AccessPolicy.ReEntryRule.BLOCK_WHILE_OPEN, false);
        assertThat(service.checkIn(request()).isAllowed()).isTrue();

        policy(AccessPolicy.EntitlementSelection.EARLIEST_EXPIRY, false,
                AccessPolicy.ReEntryRule.BLOCK_WHILE_OPEN, true);
        CheckInResponse blocked = service.checkIn(request());
        assertThat(blocked.isAllowed()).isFalse();
        assertThat(blocked.getReasonCode()).isEqualTo(AccessReasonCode.DEBT);
    }

    // ═══════════════════════════════════════════════════════════════════
    // Entitlement selection
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("the visit records a real entitlement — never null")
    void visitHasARealEntitlement() {
        service.checkIn(request());

        ArgumentCaptor<AccessVisit> visit = ArgumentCaptor.forClass(AccessVisit.class);
        verify(visitRepository).save(visit.capture());
        // access_visits.entitlement_id is NOT NULL; the pre-BE-11 code always wrote null.
        assertThat(visit.getValue().getEntitlement()).isNotNull();
        assertThat(visit.getValue().getEntitlement().getId()).isEqualTo(ENTITLEMENT);
        assertThat(visit.getValue().getParticipant()).isNotNull();
        assertThat(visit.getValue().getCustomer()).isNotNull();
    }

    @Test
    @DisplayName("no usable entitlement is a denial, not a null visit")
    void noEntitlementDenied() {
        given(entitlementRepository.findUsableForParticipant(anyLong(), anyLong(), any(), any()))
                .willReturn(List.of());

        assertThat(service.checkIn(request()).getReasonCode())
                .isEqualTo(AccessReasonCode.NO_ENTITLEMENT);
        verify(visitRepository, never()).save(any());
    }

    @Test
    @DisplayName("REQUIRE_EXPLICIT lists the candidate packages instead of guessing")
    void multiplePackagesRequireChoice() {
        MembershipEntitlement other = entitlement(3002L, false, 1);
        other.getMembership().setId(1002L);
        given(entitlementRepository.findUsableForParticipant(anyLong(), anyLong(), any(), any()))
                .willReturn(List.of(entitlement(ENTITLEMENT, false, 1), other));
        policy(AccessPolicy.EntitlementSelection.REQUIRE_EXPLICIT, false,
                AccessPolicy.ReEntryRule.BLOCK_WHILE_OPEN, false);

        CheckInResponse response = service.checkIn(request());

        assertThat(response.getReasonCode()).isEqualTo(AccessReasonCode.MULTIPLE_PACKAGES);
        assertThat(response.getCandidateMembershipIds()).containsExactlyInAnyOrder("1001", "1002");
        verify(visitRepository, never()).save(any());
    }

    @Test
    @DisplayName("EARLIEST_EXPIRY spends the package that would expire first")
    void earliestExpiryChosen() {
        MembershipEntitlement soon = entitlement(3002L, false, 1);
        soon.getMembership().setId(1002L);
        soon.getMembership().setValidUntil(OffsetDateTime.now().plusDays(3));
        given(entitlementRepository.findUsableForParticipant(anyLong(), anyLong(), any(), any()))
                .willReturn(List.of(entitlement(ENTITLEMENT, false, 1), soon));

        service.checkIn(request());

        ArgumentCaptor<AccessVisit> visit = ArgumentCaptor.forClass(AccessVisit.class);
        verify(visitRepository).save(visit.capture());
        assertThat(visit.getValue().getEntitlement().getId()).isEqualTo(3002L);
    }

    @Test
    @DisplayName("an explicitly named package that is not usable is refused")
    void namedPackageMustBeUsable() {
        CheckInRequest req = request();
        req.setMembershipId(9999L);

        assertThat(service.checkIn(req).getReasonCode())
                .isEqualTo(AccessReasonCode.NO_ENTITLEMENT);
    }

    // ═══════════════════════════════════════════════════════════════════
    // Deduction
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("no ledger entry is written when policy does not deduct on entry")
    void noDeductionWhenPolicySaysSo() {
        service.checkIn(request());

        verify(usageLedgerRepository, never()).save(any());
    }

    @Test
    @DisplayName("deducting writes one negative consume entry linked to the visit")
    void deductionWritesConsumeEntry() {
        policy(AccessPolicy.EntitlementSelection.EARLIEST_EXPIRY, true,
                AccessPolicy.ReEntryRule.BLOCK_WHILE_OPEN, false);
        given(entitlementRepository.findUsableForParticipant(anyLong(), anyLong(), any(), any()))
                .willReturn(List.of(entitlement(ENTITLEMENT, false, 2)));

        CheckInResponse response = service.checkIn(request());

        ArgumentCaptor<UsageLedger> ledger = ArgumentCaptor.forClass(UsageLedger.class);
        verify(usageLedgerRepository).save(ledger.capture());
        assertThat(ledger.getValue().getEntryType()).isEqualTo("consume");
        // ck_usage_ledger_3: a consume entry must be negative.
        assertThat(ledger.getValue().getDeltaUnits()).isEqualTo(-2);
        assertThat(ledger.getValue().getAccessVisitId()).isEqualTo(VISIT);
        assertThat(ledger.getValue().getIdempotencyKey()).isEqualTo("visit-consume:" + VISIT);
        assertThat(response.getUnitsDeducted()).isEqualTo(2);
    }

    @Test
    @DisplayName("an unlimited entitlement is never deducted")
    void unlimitedIsNotDeducted() {
        policy(AccessPolicy.EntitlementSelection.EARLIEST_EXPIRY, true,
                AccessPolicy.ReEntryRule.BLOCK_WHILE_OPEN, false);
        given(entitlementRepository.findUsableForParticipant(anyLong(), anyLong(), any(), any()))
                .willReturn(List.of(entitlement(ENTITLEMENT, true, 1)));

        assertThat(service.checkIn(request()).getUnitsDeducted()).isNull();
        verify(usageLedgerRepository, never()).save(any());
    }

    // ═══════════════════════════════════════════════════════════════════
    // Idempotency and re-entry
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("a repeated scan with the same key returns the first visit and deducts nothing")
    void scanReplayReturnsFirstVisit() {
        AccessVisit already = AccessVisit.builder().id(VISIT).tenant(tenant())
                .participant(participant()).entitlement(entitlement(ENTITLEMENT, false, 1))
                .checkedInAt(OffsetDateTime.now().minusMinutes(2)).build();
        given(visitRepository.findByTenantIdAndIdempotencyKey(TENANT, "checkin:GATE-1:scan-1"))
                .willReturn(Optional.of(already));

        CheckInResponse response = service.checkIn(request());

        assertThat(response.isAllowed()).isTrue();
        assertThat(response.getVisitId()).isEqualTo("5001");
        assertThat(response.getReplay()).isTrue();
        verify(visitRepository, never()).save(any());
        verify(usageLedgerRepository, never()).save(any());
    }

    @Test
    @DisplayName("the visit key comes from the request, not a fresh UUID per call")
    void visitKeyComesFromTheRequest() {
        service.checkIn(request());

        ArgumentCaptor<AccessVisit> visit = ArgumentCaptor.forClass(AccessVisit.class);
        verify(visitRepository).save(visit.capture());
        assertThat(visit.getValue().getIdempotencyKey()).isEqualTo("checkin:GATE-1:scan-1");
    }

    @Test
    @DisplayName("without a client key the derived key is still stable for the same scan")
    void derivedKeyIsStable() {
        CheckInRequest req = request();
        req.setIdempotencyKey(null);

        service.checkIn(req);
        service.checkIn(req);

        ArgumentCaptor<AccessVisit> visit = ArgumentCaptor.forClass(AccessVisit.class);
        verify(visitRepository, times(2)).save(visit.capture());
        // Same participant, branch and minute: the unique index collides rather than the
        // application creating two visits for one double-fired scan.
        assertThat(visit.getAllValues().get(0).getIdempotencyKey())
                .isEqualTo(visit.getAllValues().get(1).getIdempotencyKey());
        assertThat(visit.getAllValues().get(0).getIdempotencyKey()).startsWith("checkin:2001:7:");
    }

    @Test
    @DisplayName("BLOCK_WHILE_OPEN refuses a second entry while a visit is open")
    void alreadyInsideBlocked() {
        given(visitRepository.findOpenForParticipant(TENANT, PARTICIPANT))
                .willReturn(Optional.of(AccessVisit.builder().id(4999L).tenant(tenant())
                        .participant(participant()).checkedInAt(OffsetDateTime.now().minusHours(1))
                        .build()));

        CheckInResponse response = service.checkIn(request());

        assertThat(response.getReasonCode()).isEqualTo(AccessReasonCode.ALREADY_INSIDE);
        verify(visitRepository, never()).save(any());
    }

    @Test
    @DisplayName("FREE_SAME_DAY returns the open visit without deducting again")
    void freeSameDayReuses() {
        policy(AccessPolicy.EntitlementSelection.EARLIEST_EXPIRY, true,
                AccessPolicy.ReEntryRule.FREE_SAME_DAY, false);
        AccessVisit open = AccessVisit.builder().id(4999L).tenant(tenant())
                .participant(participant()).entitlement(entitlement(ENTITLEMENT, false, 1))
                .checkedInAt(OffsetDateTime.now().minusHours(1)).build();
        given(visitRepository.findOpenForParticipant(TENANT, PARTICIPANT)).willReturn(Optional.of(open));

        CheckInResponse response = service.checkIn(request());

        assertThat(response.isAllowed()).isTrue();
        assertThat(response.getVisitId()).isEqualTo("4999");
        verify(usageLedgerRepository, never()).save(any());
    }

    @Test
    @DisplayName("AUTO_CLOSE_PREVIOUS closes the open visit before opening a new one")
    void autoClosePrevious() {
        policy(AccessPolicy.EntitlementSelection.EARLIEST_EXPIRY, false,
                AccessPolicy.ReEntryRule.AUTO_CLOSE_PREVIOUS, false);
        AccessVisit open = AccessVisit.builder().id(4999L).tenant(tenant())
                .participant(participant()).checkedInAt(OffsetDateTime.now().minusHours(1)).build();
        given(visitRepository.findOpenForParticipant(TENANT, PARTICIPANT)).willReturn(Optional.of(open));

        service.checkIn(request());

        assertThat(open.getCheckedOutAt()).isNotNull();
        assertThat(open.getCheckoutSource()).isEqualTo("auto");
        verify(visitRepository, times(2)).save(any(AccessVisit.class));
    }

    // ═══════════════════════════════════════════════════════════════════
    // Attempts
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("a denied attempt is recorded but creates no visit")
    void deniedAttemptCreatesNoVisit() {
        eligibilityFails(ConditionCode.BRANCH_ALLOWED);

        service.checkIn(request());

        AccessAttempt attempt = capturedAttempt();
        assertThat(attempt.getResult()).isEqualTo("denied");
        assertThat(attempt.getReasonCode()).isEqualTo(AccessReasonCode.WRONG_BRANCH);
        assertThat(attempt.getAccessVisit()).isNull();
        verify(visitRepository, never()).save(any());
    }

    @Test
    @DisplayName("an allowed attempt is recorded and linked to the visit it produced")
    void allowedAttemptLinksToVisit() {
        service.checkIn(request());

        AccessAttempt attempt = capturedAttempt();
        assertThat(attempt.getResult()).isEqualTo("allowed");
        assertThat(attempt.getReasonCode()).isNull();
        assertThat(attempt.getAccessVisit()).isNotNull();
        assertThat(attempt.getAccessVisit().getId()).isEqualTo(VISIT);
    }

    // ═══════════════════════════════════════════════════════════════════
    // Check-out
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("check-out closes the visit and deducts nothing")
    void checkOutClosesVisit() {
        AccessVisit visit = AccessVisit.builder().id(VISIT).tenant(tenant())
                .branch(branchOf()).participant(participant())
                .entitlement(entitlement(ENTITLEMENT, false, 1))
                .checkedInAt(OffsetDateTime.now().minusHours(1)).build();
        given(visitRepository.findByTenantIdAndId(TENANT, VISIT)).willReturn(Optional.of(visit));
        given(visitRepository.save(any(AccessVisit.class))).willAnswer(i -> i.getArgument(0));

        service.checkOut(VISIT);

        assertThat(visit.getCheckedOutAt()).isNotNull();
        assertThat(visit.getCheckoutSource()).isEqualTo("manual");
        // The unit, if any, was taken on the way in.
        verify(usageLedgerRepository, never()).save(any());
    }

    @Test
    @DisplayName("repeating check-out keeps the first time and writes nothing more")
    void checkOutIsIdempotent() {
        OffsetDateTime firstCheckout = OffsetDateTime.of(2026, 9, 18, 10, 0, 0, 0, ZoneOffset.ofHours(7));
        AccessVisit visit = AccessVisit.builder().id(VISIT).tenant(tenant())
                .branch(branchOf()).participant(participant())
                .entitlement(entitlement(ENTITLEMENT, false, 1))
                .checkedInAt(firstCheckout.minusHours(1))
                .checkedOutAt(firstCheckout).build();
        given(visitRepository.findByTenantIdAndId(TENANT, VISIT)).willReturn(Optional.of(visit));

        service.checkOut(VISIT);

        assertThat(visit.getCheckedOutAt())
                .as("when someone left is a fact; a second scan does not change it")
                .isEqualTo(firstCheckout);
        verify(visitRepository, never()).save(any());
        verify(usageLedgerRepository, never()).save(any());
    }

    private Branch branchOf() {
        Branch b = new Branch();
        b.setId(BRANCH);
        return b;
    }

    // ═══════════════════════════════════════════════════════════════════
    // Reads
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("active visits are paginated, scoped and returned as DTOs")
    void activeVisitsArePaginatedDtos() {
        given(visitRepository.findOpenByBranch(eq(TENANT), eq(BRANCH), any()))
                .willReturn(new PageImpl<>(List.of(
                        AccessVisit.builder().id(VISIT).tenant(tenant()).branch(branchOf())
                                .participant(participant())
                                .checkedInAt(OffsetDateTime.now()).build()),
                        PageRequest.of(0, 50), 120));

        var page = service.activeVisits(BRANCH, PageRequest.of(0, 50));

        assertThat(page.getTotalElements()).isEqualTo(120);
        assertThat(page.getContent().get(0).getId()).isEqualTo("5001");
        verify(permissionEvaluator).requirePermission(any(), eq(CheckInService.PERM_READ), eq(BRANCH));
    }
}
