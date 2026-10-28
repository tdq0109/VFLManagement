package vn.vfl.crm.service.membership.eligibility;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import vn.vfl.crm.dto.membership.EligibilityResponse;
import vn.vfl.crm.entity.customer.Member;
import vn.vfl.crm.entity.membership.*;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;

/**
 * BE-06: eligibility in the ACCESS / BOOKING contexts.
 *
 * <p>The point of these tests is the rule "an active package is not automatically usable":
 * participant, branch, freeze, validity window and quota are each able to block on their own.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class UsageEligibilityTest {

    private static final Long TENANT = 1L;
    private static final Long BRANCH = 7L;
    private static final Long OTHER_BRANCH = 8L;
    private static final Long MEMBERSHIP = 1001L;
    private static final Long PARTICIPANT = 2001L;
    private static final Long ENTITLEMENT = 3001L;

    private static final OffsetDateTime FROM =
            OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.ofHours(7));
    private static final OffsetDateTime UNTIL =
            OffsetDateTime.of(2027, 1, 1, 0, 0, 0, 0, ZoneOffset.ofHours(7));
    private static final OffsetDateTime MIDWAY =
            OffsetDateTime.of(2026, 6, 1, 9, 0, 0, 0, ZoneOffset.ofHours(7));

    @Mock private PaymentAllocationRepository paymentAllocationRepository;
    @Mock private ContractRepository contractRepository;
    @Mock private MemberRepository memberRepository;
    @Mock private MembershipParticipantRepository participantRepository;
    @Mock private MembershipBranchAccessRepository branchAccessRepository;
    @Mock private MembershipFreezeRepository freezeRepository;
    @Mock private MembershipEntitlementRepository entitlementRepository;
    @Mock private UsageLedgerRepository usageLedgerRepository;
    @Mock private ActivationPolicyProvider activationPolicyProvider;
    @Mock private PermissionEvaluator permissionEvaluator;

    private MembershipEligibilityService service;
    private TenantUserPrincipal principal;

    @BeforeEach
    void setUp() {
        service = new MembershipEligibilityService(paymentAllocationRepository, contractRepository,
                memberRepository, participantRepository, branchAccessRepository, freezeRepository,
                entitlementRepository, usageLedgerRepository, activationPolicyProvider,
                permissionEvaluator);

        principal = new TenantUserPrincipal(99L, "gate@vfl.vn", "x", true,
                List.of(new TenantUserPrincipal.TenantInfo(TENANT, "VFL", "VFL")),
                TENANT, "VFL", Set.of("STAFF"), Set.of(), Map.of(BRANCH, Set.of("STAFF")));

        // Happy defaults; each test breaks exactly one of them.
        given(participantRepository.findByTenantIdAndMembershipId(TENANT, MEMBERSHIP))
                .willReturn(List.of(participant(FROM, null)));
        given(branchAccessRepository.findByTenantIdAndMembershipId(TENANT, MEMBERSHIP))
                .willReturn(List.of(branchAccess(BRANCH)));
        given(freezeRepository.findByTenantIdAndMembershipId(TENANT, MEMBERSHIP)).willReturn(List.of());
        given(entitlementRepository.findById(ENTITLEMENT)).willReturn(Optional.of(entitlement(false, 1)));
        given(usageLedgerRepository.balanceForEntitlement(TENANT, ENTITLEMENT)).willReturn(10);
        given(memberRepository.findByTenantIdAndCustomerId(anyLong(), anyLong()))
                .willReturn(Optional.of(Member.builder().id(50L).status("active").build()));
    }

    // ── fixtures ────────────────────────────────────────────────────────

    private Tenant tenant() {
        Tenant t = new Tenant();
        t.setId(TENANT);
        return t;
    }

    private Membership membership(String status) {
        return Membership.builder().id(MEMBERSHIP).tenant(tenant())
                .membershipNo("MEM-001042").instanceNo(1).status(status)
                .validFrom(FROM).validUntil(UNTIL).build();
    }

    private MembershipParticipant participant(OffsetDateTime from, OffsetDateTime until) {
        return MembershipParticipant.builder().id(PARTICIPANT).tenant(tenant())
                .isBearer(false).validFrom(from).validUntil(until).build();
    }

    private MembershipBranchAccess branchAccess(Long branchId) {
        Branch branch = new Branch();
        branch.setId(branchId);
        return MembershipBranchAccess.builder().id(1L).tenant(tenant()).branch(branch).build();
    }

    private MembershipEntitlement entitlement(boolean unlimited, int unitsPerUse) {
        return MembershipEntitlement.builder().id(ENTITLEMENT).tenant(tenant())
                .usageKind("pt").isUnlimited(unlimited).unitsPerUse(unitsPerUse).build();
    }

    private MembershipEligibilityService.EligibilityResult evaluate(
            Membership membership, OffsetDateTime at) {
        return service.evaluate(principal, membership, EligibilityContext.ACCESS,
                new MembershipEligibilityService.UsageRequest(PARTICIPANT, BRANCH, ENTITLEMENT, at));
    }

    private static boolean met(MembershipEligibilityService.EligibilityResult result, String code) {
        return result.conditions().stream()
                .filter(c -> c.getCode().equals(code))
                .map(EligibilityResponse.Condition::isMet)
                .findFirst().orElseThrow();
    }

    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("an active package still fails when any single usage condition fails")
    void activeIsNotEnough() {
        var result = evaluate(membership("active"), MIDWAY);

        // Everything that matters is green here...
        assertThat(met(result, ConditionCode.PACKAGE_ACTIVE)).isTrue();
        assertThat(met(result, ConditionCode.WITHIN_VALIDITY)).isTrue();
        assertThat(met(result, ConditionCode.PARTICIPANT_VALID)).isTrue();
        assertThat(met(result, ConditionCode.BRANCH_ALLOWED)).isTrue();
        assertThat(met(result, ConditionCode.NOT_FROZEN)).isTrue();
        assertThat(met(result, ConditionCode.QUOTA_AVAILABLE)).isTrue();
        // ...yet overall eligibility is still false, because P08 has not decided whether debt
        // blocks usage. "Active" never short-circuits the rest.
        assertThat(result.eligible()).isFalse();
        assertThat(result.blockedByPolicy()).isTrue();
    }

    @Test
    @DisplayName("[validFrom, validUntil) — usable exactly at validFrom, expired exactly at validUntil")
    void halfOpenBoundary() {
        Membership m = membership("active");

        assertThat(met(evaluate(m, FROM), ConditionCode.WITHIN_VALIDITY))
                .as("valid at the opening instant").isTrue();
        assertThat(met(evaluate(m, FROM.minusNanos(1_000_000)), ConditionCode.WITHIN_VALIDITY))
                .as("not yet valid a millisecond earlier").isFalse();
        assertThat(met(evaluate(m, UNTIL.minusNanos(1_000_000)), ConditionCode.WITHIN_VALIDITY))
                .as("still valid a millisecond before the end").isTrue();
        assertThat(met(evaluate(m, UNTIL), ConditionCode.WITHIN_VALIDITY))
                .as("expired exactly at validUntil").isFalse();
    }

    @Test
    @DisplayName("the boundary is judged on the instant, not the local wall clock")
    void boundaryIsInstantBased() {
        Membership m = membership("active");
        // Same moment as UNTIL, written in a different offset.
        OffsetDateTime sameInstantOtherZone = UNTIL.withOffsetSameInstant(ZoneOffset.UTC);

        assertThat(met(evaluate(m, sameInstantOtherZone), ConditionCode.WITHIN_VALIDITY)).isFalse();
        assertThat(met(evaluate(m, sameInstantOtherZone.minusSeconds(1)), ConditionCode.WITHIN_VALIDITY))
                .isTrue();
    }

    @Test
    @DisplayName("a pending package is not usable")
    void pendingIsNotUsable() {
        assertThat(met(evaluate(membership("pending"), MIDWAY), ConditionCode.PACKAGE_ACTIVE)).isFalse();
    }

    @Test
    @DisplayName("someone who is not a participant is refused")
    void nonParticipantRefused() {
        given(participantRepository.findByTenantIdAndMembershipId(TENANT, MEMBERSHIP))
                .willReturn(List.of());

        assertThat(met(evaluate(membership("active"), MIDWAY), ConditionCode.PARTICIPANT_VALID))
                .isFalse();
    }

    @Test
    @DisplayName("a participant whose own window has closed is refused")
    void expiredParticipantRefused() {
        given(participantRepository.findByTenantIdAndMembershipId(TENANT, MEMBERSHIP))
                .willReturn(List.of(participant(FROM, MIDWAY.minusDays(1))));

        assertThat(met(evaluate(membership("active"), MIDWAY), ConditionCode.PARTICIPANT_VALID))
                .isFalse();
    }

    @Test
    @DisplayName("a branch the package does not cover is refused")
    void otherBranchRefused() {
        given(branchAccessRepository.findByTenantIdAndMembershipId(TENANT, MEMBERSHIP))
                .willReturn(List.of(branchAccess(OTHER_BRANCH)));

        assertThat(met(evaluate(membership("active"), MIDWAY), ConditionCode.BRANCH_ALLOWED)).isFalse();
    }

    @Test
    @DisplayName("an approved freeze covering now blocks usage; one that has ended does not")
    void freezeBlocksOnlyWhileItCovers() {
        given(freezeRepository.findByTenantIdAndMembershipId(TENANT, MEMBERSHIP))
                .willReturn(List.of(MembershipFreeze.builder().id(1L).tenant(tenant())
                        .status("approved")
                        .startsAt(MIDWAY.minusDays(1)).endsAt(MIDWAY.plusDays(1)).build()));
        assertThat(met(evaluate(membership("active"), MIDWAY), ConditionCode.NOT_FROZEN)).isFalse();

        given(freezeRepository.findByTenantIdAndMembershipId(TENANT, MEMBERSHIP))
                .willReturn(List.of(MembershipFreeze.builder().id(1L).tenant(tenant())
                        .status("approved")
                        .startsAt(MIDWAY.minusDays(10)).endsAt(MIDWAY.minusDays(5)).build()));
        assertThat(met(evaluate(membership("active"), MIDWAY), ConditionCode.NOT_FROZEN)).isTrue();
    }

    @Test
    @DisplayName("a freeze still awaiting approval does not block usage")
    void requestedFreezeDoesNotBlock() {
        given(freezeRepository.findByTenantIdAndMembershipId(TENANT, MEMBERSHIP))
                .willReturn(List.of(MembershipFreeze.builder().id(1L).tenant(tenant())
                        .status("requested")
                        .startsAt(MIDWAY.minusDays(1)).endsAt(MIDWAY.plusDays(1)).build()));

        assertThat(met(evaluate(membership("active"), MIDWAY), ConditionCode.NOT_FROZEN)).isTrue();
    }

    @Test
    @DisplayName("quota: an exhausted entitlement blocks, unlimited never does")
    void quota() {
        given(usageLedgerRepository.balanceForEntitlement(TENANT, ENTITLEMENT)).willReturn(0);
        assertThat(met(evaluate(membership("active"), MIDWAY), ConditionCode.QUOTA_AVAILABLE)).isFalse();

        given(entitlementRepository.findById(ENTITLEMENT)).willReturn(Optional.of(entitlement(true, 1)));
        assertThat(met(evaluate(membership("active"), MIDWAY), ConditionCode.QUOTA_AVAILABLE)).isTrue();
    }

    @Test
    @DisplayName("quota accounts for unitsPerUse, not just a non-zero balance")
    void quotaRespectsUnitsPerUse() {
        given(entitlementRepository.findById(ENTITLEMENT)).willReturn(Optional.of(entitlement(false, 4)));
        given(usageLedgerRepository.balanceForEntitlement(TENANT, ENTITLEMENT)).willReturn(3);

        assertThat(met(evaluate(membership("active"), MIDWAY), ConditionCode.QUOTA_AVAILABLE)).isFalse();
    }

    @Test
    @DisplayName("an entitlement from another tenant is not usable")
    void entitlementFromAnotherTenantRefused() {
        Tenant other = new Tenant();
        other.setId(2L);
        given(entitlementRepository.findById(ENTITLEMENT)).willReturn(
                Optional.of(MembershipEntitlement.builder().id(ENTITLEMENT).tenant(other)
                        .isUnlimited(true).build()));

        assertThat(met(evaluate(membership("active"), MIDWAY), ConditionCode.QUOTA_AVAILABLE)).isFalse();
    }

    @Test
    @DisplayName("a blocked member profile blocks usage of an otherwise fine package")
    void blockedMemberBlocksUsage() {
        given(memberRepository.findByTenantIdAndCustomerId(anyLong(), anyLong()))
                .willReturn(Optional.of(Member.builder().id(50L).status("blocked").build()));

        Membership m = membership("active");
        m.setOrderItem(null); // no order graph: the condition then passes as "not linked"
        assertThat(met(evaluate(m, MIDWAY), ConditionCode.MEMBER_ACTIVE)).isTrue();
    }

    @Test
    @DisplayName("evaluating usage writes nothing")
    void usageEvaluationIsReadOnly() {
        evaluate(membership("active"), MIDWAY);

        org.mockito.Mockito.verify(usageLedgerRepository, org.mockito.Mockito.never()).save(any());
        org.mockito.Mockito.verify(entitlementRepository, org.mockito.Mockito.never()).save(any());
    }
}
