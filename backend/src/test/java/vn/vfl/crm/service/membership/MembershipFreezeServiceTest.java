package vn.vfl.crm.service.membership;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.membership.FreezeDecisionRequest;
import vn.vfl.crm.dto.membership.FreezeRequest;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipChange;
import vn.vfl.crm.entity.membership.MembershipFreeze;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.*;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.membership.freeze.FreezePolicy;
import vn.vfl.crm.service.membership.freeze.FreezePolicyProvider;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

/**
 * BE-08: freeze with approval.
 *
 * <p>The central rule under test is that a submission has no effect at all, and that only an
 * approval — under a configured P04 — can compensate the package's validity, once.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MembershipFreezeServiceTest {

    private static final Long TENANT = 1L;
    private static final Long BRANCH = 7L;
    private static final Long MEMBERSHIP = 1001L;
    private static final Long FREEZE = 5001L;

    private static final OffsetDateTime VALID_UNTIL =
            OffsetDateTime.of(2027, 1, 1, 0, 0, 0, 0, ZoneOffset.ofHours(7));
    private static final OffsetDateTime FROM =
            OffsetDateTime.of(2026, 6, 1, 0, 0, 0, 0, ZoneOffset.ofHours(7));
    private static final OffsetDateTime TO =
            OffsetDateTime.of(2026, 7, 1, 0, 0, 0, 0, ZoneOffset.ofHours(7));
    private static final OffsetDateTime VERSION =
            OffsetDateTime.of(2026, 5, 1, 10, 0, 0, 0, ZoneOffset.ofHours(7));

    @Mock private MembershipFreezeRepository freezeRepository;
    @Mock private MembershipRepository membershipRepository;
    @Mock private MembershipChangeRepository membershipChangeRepository;
    @Mock private UserRepository userRepository;
    @Mock private FreezePolicyProvider freezePolicyProvider;
    @Mock private PermissionEvaluator permissionEvaluator;
    @Mock private AuditService auditService;

    private MembershipFreezeService service;

    @BeforeEach
    void setUp() {
        service = new MembershipFreezeService(freezeRepository, membershipRepository,
                membershipChangeRepository, userRepository, freezePolicyProvider,
                permissionEvaluator, auditService, new MembershipDtoMapper());

        TenantUserPrincipal principal = new TenantUserPrincipal(
                99L, "manager@vfl.vn", "x", true,
                List.of(new TenantUserPrincipal.TenantInfo(TENANT, "VFL", "VFL")),
                TENANT, "VFL", Set.of("LEADER"), Set.of(), Map.of(BRANCH, Set.of("LEADER")));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));

        given(permissionEvaluator.hasPermission(any(), anyString(), any())).willReturn(true);
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP))
                .willReturn(Optional.of(membership("active")));
        given(userRepository.getReferenceById(anyLong()))
                .willReturn(User.builder().id(99L).login("manager@vfl.vn").build());
        given(freezeRepository.countOverlapping(anyLong(), anyLong(), any(), any(), any()))
                .willReturn(0L);
        given(freezeRepository.countByTenantIdAndMembershipIdAndStatusIn(anyLong(), anyLong(), any()))
                .willReturn(0L);
        given(freezeRepository.findByTenantIdAndMembershipIdAndIdempotencyReason(
                anyLong(), anyLong(), anyString())).willReturn(Optional.empty());
        given(freezeRepository.save(any(MembershipFreeze.class))).willAnswer(i -> {
            MembershipFreeze f = i.getArgument(0);
            if (f.getId() == null) {
                f.setId(FREEZE);
            }
            return f;
        });
        given(membershipRepository.save(any(Membership.class))).willAnswer(i -> i.getArgument(0));
        given(membershipChangeRepository.save(any(MembershipChange.class)))
                .willAnswer(i -> i.getArgument(0));
        given(membershipChangeRepository.existsByTenantIdAndFreezeId(anyLong(), anyLong()))
                .willReturn(false);
        given(freezePolicyProvider.forTenant(TENANT)).willReturn(Optional.empty()); // P04 open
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

    private Membership membership(String status) {
        Branch branch = new Branch();
        branch.setId(BRANCH);
        Order order = Order.builder().id(300L).tenant(tenant()).branch(branch).status("confirmed").build();
        OrderItem item = OrderItem.builder().id(500L).tenant(tenant()).order(order).build();
        return Membership.builder().id(MEMBERSHIP).tenant(tenant()).orderItem(item)
                .membershipNo("MEM-001042").status(status)
                .validUntil(VALID_UNTIL)
                .maxFreezeCountSnapshot(2).maxFreezeDaysSnapshot(60)
                .build();
    }

    private MembershipFreeze freeze(String status) {
        return MembershipFreeze.builder().id(FREEZE).tenant(tenant())
                .membership(membership("active"))
                .startsAt(FROM).endsAt(TO).status(status)
                .reason("Chan thuong").updatedAt(VERSION).build();
    }

    private FreezeRequest request() {
        return FreezeRequest.builder().freezeFrom(FROM).freezeTo(TO)
                .reason("Chan thuong, nghi tap 1 thang").build();
    }

    private void p04(FreezePolicy.DayCountRule rule, boolean extendsValidity,
                     boolean allowFuture, boolean reversalOnCancel) {
        given(freezePolicyProvider.forTenant(TENANT)).willReturn(Optional.of(
                new FreezePolicy(rule, extendsValidity, null, null, allowFuture, reversalOnCancel)));
    }

    // ═══════════════════════════════════════════════════════════════════
    // Submit has no effect
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("submit creates a 'requested' row — the schema has no 'pending' status")
    void submitUsesRequestedStatus() {
        service.requestFreeze(MEMBERSHIP, request());

        ArgumentCaptor<MembershipFreeze> saved = ArgumentCaptor.forClass(MembershipFreeze.class);
        verify(freezeRepository).save(saved.capture());
        // ck_membership_freezes_2 allows requested|approved|rejected|cancelled only.
        assertThat(saved.getValue().getStatus()).isEqualTo("requested");
    }

    @Test
    @DisplayName("submit does NOT extend validity and does not touch the package")
    void submitHasNoSideEffects() {
        Membership m = membership("active");
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(m));

        service.requestFreeze(MEMBERSHIP, request());

        assertThat(m.getValidUntil())
                .as("a mere request must not lengthen the package")
                .isEqualTo(VALID_UNTIL);
        assertThat(m.getStatus()).isEqualTo("active");
        verify(membershipRepository, never()).save(any());
        verify(membershipChangeRepository, never()).save(any());
    }

    @Test
    @DisplayName("submit works while P04 is open — submission is accepted, approval is not")
    void submitWorksWithoutPolicy() {
        // P04 unconfigured by setUp.
        service.requestFreeze(MEMBERSHIP, request());

        verify(freezeRepository).save(any(MembershipFreeze.class));
    }

    @Test
    @DisplayName("submit does not check the days limit — measuring days needs P04's rule")
    void submitDoesNotGuessDayCount() {
        Membership m = membership("active");
        m.setMaxFreezeDaysSnapshot(5); // the window is ~30 days
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(m));

        // Accepted: P04's default is "submission accepted". The length is judged at approval,
        // once there is an approved way to count a day.
        service.requestFreeze(MEMBERSHIP, request());
        verify(freezeRepository).save(any(MembershipFreeze.class));
    }

    @Test
    @DisplayName("a non-active package cannot be frozen")
    void inactivePackageRejected() {
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP))
                .willReturn(Optional.of(membership("pending")));

        assertThatThrownBy(() -> service.requestFreeze(MEMBERSHIP, request()))
                .isInstanceOf(StateConflictException.class);
        verify(freezeRepository, never()).save(any());
    }

    @Test
    @DisplayName("an inverted window is a field error")
    void invertedWindowRejected() {
        FreezeRequest bad = FreezeRequest.builder()
                .freezeFrom(TO).freezeTo(FROM).reason("x").build();

        assertThatThrownBy(() -> service.requestFreeze(MEMBERSHIP, bad))
                .isInstanceOf(FieldValidationException.class);
        verify(freezeRepository, never()).save(any());
    }

    // ═══════════════════════════════════════════════════════════════════
    // Overlap and limits
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("an overlapping live freeze blocks a new request")
    void overlapRejected() {
        given(freezeRepository.countOverlapping(eq(TENANT), eq(MEMBERSHIP), any(), any(), any()))
                .willReturn(1L);

        assertThatThrownBy(() -> service.requestFreeze(MEMBERSHIP, request()))
                .isInstanceOf(StateConflictException.class)
                .extracting(e -> ((StateConflictException) e).getCode())
                .isEqualTo("FREEZE_OVERLAP");
        verify(freezeRepository, never()).save(any());
    }

    @Test
    @DisplayName("the package is locked before the overlap check")
    void lockPrecedesOverlapCheck() {
        service.requestFreeze(MEMBERSHIP, request());

        // Otherwise two concurrent submissions both see no overlap and both land.
        var order = inOrder(freezeRepository);
        order.verify(freezeRepository).lockMembershipFreezes(anyInt(), eq(MEMBERSHIP));
        order.verify(freezeRepository).countOverlapping(eq(TENANT), eq(MEMBERSHIP), any(), any(), any());
    }

    @Test
    @DisplayName("overlap counts only live freezes — rejected and cancelled occupy nothing")
    void overlapConsidersOnlyLiveStatuses() {
        service.requestFreeze(MEMBERSHIP, request());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<String>> statuses = ArgumentCaptor.forClass(Collection.class);
        verify(freezeRepository).countOverlapping(eq(TENANT), eq(MEMBERSHIP), any(), any(),
                statuses.capture());
        assertThat(statuses.getValue()).containsExactlyInAnyOrder("requested", "approved");
    }

    @Test
    @DisplayName("the count limit uses the sold snapshot and counts live freezes")
    void countLimitEnforced() {
        given(freezeRepository.countByTenantIdAndMembershipIdAndStatusIn(eq(TENANT), eq(MEMBERSHIP), any()))
                .willReturn(2L); // snapshot allows 2

        assertThatThrownBy(() -> service.requestFreeze(MEMBERSHIP, request()))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("FREEZE_COUNT_LIMIT_REACHED");
    }

    @Test
    @DisplayName("a repeated submission with the same key returns the existing request")
    void submitIsIdempotent() {
        MembershipFreeze already = freeze("requested");
        given(freezeRepository.findByTenantIdAndMembershipIdAndIdempotencyReason(
                eq(TENANT), eq(MEMBERSHIP), anyString())).willReturn(Optional.of(already));

        FreezeRequest req = request();
        req.setIdempotencyKey("frz:1001:abc");

        var response = service.requestFreeze(MEMBERSHIP, req);

        assertThat(response.getId()).isEqualTo("5001");
        verify(freezeRepository, never()).save(any());
    }

    // ═══════════════════════════════════════════════════════════════════
    // Approval under P04
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("approval is refused while P04 is unconfigured")
    void approveRefusedWithoutPolicy() {
        given(freezeRepository.findByTenantIdAndId(TENANT, FREEZE))
                .willReturn(Optional.of(freeze("requested")));

        assertThatThrownBy(() -> service.approve(FREEZE, null))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("POLICY_NOT_CONFIGURED");
        verify(membershipChangeRepository, never()).save(any());
        verify(membershipRepository, never()).save(any());
    }

    @Test
    @DisplayName("approval compensates validity through a membership_changes row, once")
    void approvalCompensatesThroughAChange() {
        MembershipFreeze f = freeze("requested");
        Membership m = f.getMembership();
        given(freezeRepository.findByTenantIdAndId(TENANT, FREEZE)).willReturn(Optional.of(f));
        p04(FreezePolicy.DayCountRule.CALENDAR_DAYS, true, true, false);

        service.approve(FREEZE, FreezeDecisionRequest.builder().idempotencyKey("ap:1").build());

        assertThat(f.getStatus()).isEqualTo("approved");

        ArgumentCaptor<MembershipChange> change = ArgumentCaptor.forClass(MembershipChange.class);
        verify(membershipChangeRepository).save(change.capture());
        // The change is the SOURCE of the extra days; days are never added from the freeze alone.
        assertThat(change.getValue().getChangeType()).isEqualTo("freeze_extension");
        assertThat(change.getValue().getFreeze()).isSameAs(f);
        assertThat(change.getValue().getOldValidUntil()).isEqualTo(VALID_UNTIL);
        assertThat(change.getValue().getNewValidUntil()).isEqualTo(m.getValidUntil());
        assertThat(m.getValidUntil()).isAfter(VALID_UNTIL);
    }

    @Test
    @DisplayName("approving twice does not compensate twice")
    void doubleApproveDoesNotExtendTwice() {
        MembershipFreeze f = freeze("requested");
        Membership m = f.getMembership();
        given(freezeRepository.findByTenantIdAndId(TENANT, FREEZE)).willReturn(Optional.of(f));
        p04(FreezePolicy.DayCountRule.CALENDAR_DAYS, true, true, false);

        service.approve(FREEZE, null);
        OffsetDateTime afterFirst = m.getValidUntil();
        service.approve(FREEZE, null); // already approved → no-op

        assertThat(m.getValidUntil()).isEqualTo(afterFirst);
        verify(membershipChangeRepository, times(1)).save(any());
    }

    @Test
    @DisplayName("an already-compensated freeze is not compensated again even if re-run")
    void existingCompensationIsNotRepeated() {
        MembershipFreeze f = freeze("requested");
        Membership m = f.getMembership();
        given(freezeRepository.findByTenantIdAndId(TENANT, FREEZE)).willReturn(Optional.of(f));
        p04(FreezePolicy.DayCountRule.CALENDAR_DAYS, true, true, false);
        // (tenant_id, freeze_id) is unique; this check stops it before the constraint does.
        given(membershipChangeRepository.existsByTenantIdAndFreezeId(TENANT, FREEZE)).willReturn(true);

        service.approve(FREEZE, null);

        assertThat(m.getValidUntil()).isEqualTo(VALID_UNTIL);
        verify(membershipChangeRepository, never()).save(any());
    }

    @Test
    @DisplayName("a policy that does not compensate leaves validity alone")
    void policyWithoutExtensionDoesNotCompensate() {
        MembershipFreeze f = freeze("requested");
        Membership m = f.getMembership();
        given(freezeRepository.findByTenantIdAndId(TENANT, FREEZE)).willReturn(Optional.of(f));
        p04(FreezePolicy.DayCountRule.CALENDAR_DAYS, false, true, false);

        service.approve(FREEZE, null);

        assertThat(f.getStatus()).isEqualTo("approved");
        assertThat(m.getValidUntil()).isEqualTo(VALID_UNTIL);
        verify(membershipChangeRepository, never()).save(any());
    }

    @Test
    @DisplayName("the two day-count rules give different answers — which is why P04 must choose")
    void dayCountRulesDiffer() {
        // 2026-06-01T00:00+07 .. 2026-07-01T00:00+07
        long blocks = MembershipFreezeService.countDays(
                new FreezePolicy(FreezePolicy.DayCountRule.TWENTY_FOUR_HOUR_BLOCKS,
                        true, null, null, true, false), FROM, TO);
        long calendar = MembershipFreezeService.countDays(
                new FreezePolicy(FreezePolicy.DayCountRule.CALENDAR_DAYS,
                        true, null, null, true, false), FROM, TO);

        assertThat(blocks).isEqualTo(30);
        assertThat(calendar).isEqualTo(31);
        assertThat(blocks).isNotEqualTo(calendar);
    }

    @Test
    @DisplayName("the days limit is enforced at approval, using the configured rule")
    void daysLimitEnforcedAtApproval() {
        MembershipFreeze f = freeze("requested");
        f.getMembership().setMaxFreezeDaysSnapshot(10);
        given(freezeRepository.findByTenantIdAndId(TENANT, FREEZE)).willReturn(Optional.of(f));
        p04(FreezePolicy.DayCountRule.CALENDAR_DAYS, true, true, false);

        assertThatThrownBy(() -> service.approve(FREEZE, null))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("FREEZE_DAYS_LIMIT_EXCEEDED");
        verify(membershipChangeRepository, never()).save(any());
    }

    @Test
    @DisplayName("a future window is refused when policy forbids it")
    void futureWindowRefusedByPolicy() {
        MembershipFreeze f = freeze("requested");
        f.setStartsAt(OffsetDateTime.now().plusDays(30));
        f.setEndsAt(OffsetDateTime.now().plusDays(40));
        given(freezeRepository.findByTenantIdAndId(TENANT, FREEZE)).willReturn(Optional.of(f));
        p04(FreezePolicy.DayCountRule.CALENDAR_DAYS, true, false, false);

        assertThatThrownBy(() -> service.approve(FREEZE, null))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("FUTURE_FREEZE_NOT_ALLOWED");
    }

    @Test
    @DisplayName("approving a future window does not mark the package frozen now")
    void approvingFutureWindowDoesNotFreezeNow() {
        MembershipFreeze f = freeze("requested");
        f.setStartsAt(OffsetDateTime.now().plusDays(30));
        f.setEndsAt(OffsetDateTime.now().plusDays(40));
        Membership m = f.getMembership();
        given(freezeRepository.findByTenantIdAndId(TENANT, FREEZE)).willReturn(Optional.of(f));
        p04(FreezePolicy.DayCountRule.CALENDAR_DAYS, true, true, false);

        service.approve(FREEZE, null);

        // Nothing sets a "frozen" flag anywhere: whether a freeze is in force is derived from
        // starts_at/ends_at by the eligibility service, so a late status job cannot be wrong.
        assertThat(m.getStatus()).isEqualTo("active");
        assertThat(f.getStatus()).isEqualTo("approved");
    }

    @Test
    @DisplayName("a stale expectedVersion blocks the decision")
    void staleVersionBlocksApproval() {
        given(freezeRepository.findByTenantIdAndId(TENANT, FREEZE))
                .willReturn(Optional.of(freeze("requested")));
        p04(FreezePolicy.DayCountRule.CALENDAR_DAYS, true, true, false);

        assertThatThrownBy(() -> service.approve(FREEZE,
                FreezeDecisionRequest.builder().expectedVersion(VERSION.minusHours(1)).build()))
                .isInstanceOf(StaleVersionException.class);
        verify(membershipChangeRepository, never()).save(any());
    }

    @Test
    @DisplayName("a freeze outside the caller's scope is not found")
    void outOfScopeFreezeNotFound() {
        given(freezeRepository.findByTenantIdAndId(TENANT, FREEZE))
                .willReturn(Optional.of(freeze("requested")));
        given(permissionEvaluator.hasPermission(any(), anyString(), any())).willReturn(false);

        assertThatThrownBy(() -> service.approve(FREEZE, null))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    // ═══════════════════════════════════════════════════════════════════
    // Reject
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("rejecting changes no dates — a rejected request never had an effect")
    void rejectionChangesNothing() {
        MembershipFreeze f = freeze("requested");
        Membership m = f.getMembership();
        given(freezeRepository.findByTenantIdAndId(TENANT, FREEZE)).willReturn(Optional.of(f));

        service.reject(FREEZE, FreezeDecisionRequest.builder().reason("Không đủ điều kiện").build());

        assertThat(f.getStatus()).isEqualTo("rejected");
        assertThat(m.getValidUntil()).isEqualTo(VALID_UNTIL);
        verify(membershipChangeRepository, never()).save(any());
        verify(membershipRepository, never()).save(any());
    }

    @Test
    @DisplayName("rejecting requires a reason")
    void rejectionRequiresReason() {
        given(freezeRepository.findByTenantIdAndId(TENANT, FREEZE))
                .willReturn(Optional.of(freeze("requested")));

        assertThatThrownBy(() -> service.reject(FREEZE, null))
                .isInstanceOf(FieldValidationException.class);
    }

    @Test
    @DisplayName("rejection does not need P04 — refusing needs no formula")
    void rejectionNeedsNoPolicy() {
        given(freezeRepository.findByTenantIdAndId(TENANT, FREEZE))
                .willReturn(Optional.of(freeze("requested")));

        service.reject(FREEZE, FreezeDecisionRequest.builder().reason("x").build());

        verify(freezeRepository).save(any(MembershipFreeze.class));
    }

    // ═══════════════════════════════════════════════════════════════════
    // Cancel: requested vs approved
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("cancelling a requested freeze is clean — nothing had happened")
    void cancelRequestedIsClean() {
        MembershipFreeze f = freeze("requested");
        Membership m = f.getMembership();
        given(freezeRepository.findByTenantIdAndId(TENANT, FREEZE)).willReturn(Optional.of(f));

        service.cancel(FREEZE, null);

        assertThat(f.getStatus()).isEqualTo("cancelled");
        assertThat(m.getValidUntil()).isEqualTo(VALID_UNTIL);
        verify(membershipChangeRepository, never()).save(any());
    }

    @Test
    @DisplayName("cancelling an approved, compensated freeze is refused without an approved reversal rule")
    void cancelApprovedCompensatedIsRefused() {
        MembershipFreeze f = freeze("approved");
        Membership m = f.getMembership();
        given(freezeRepository.findByTenantIdAndId(TENANT, FREEZE)).willReturn(Optional.of(f));
        given(membershipChangeRepository.existsByTenantIdAndFreezeId(TENANT, FREEZE)).willReturn(true);
        p04(FreezePolicy.DayCountRule.CALENDAR_DAYS, true, true, false); // reversalOnCancel = false

        assertThatThrownBy(() -> service.cancel(FREEZE, null))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("POLICY_NOT_CONFIGURED");

        // Crucially it does NOT quietly cancel while leaving the extra days in place.
        assertThat(f.getStatus()).isEqualTo("approved");
        assertThat(m.getValidUntil()).isEqualTo(VALID_UNTIL);
    }

    @Test
    @DisplayName("an approved freeze with no compensation can be cancelled")
    void cancelApprovedWithoutCompensation() {
        MembershipFreeze f = freeze("approved");
        given(freezeRepository.findByTenantIdAndId(TENANT, FREEZE)).willReturn(Optional.of(f));
        given(membershipChangeRepository.existsByTenantIdAndFreezeId(TENANT, FREEZE)).willReturn(false);
        p04(FreezePolicy.DayCountRule.CALENDAR_DAYS, false, true, false);

        service.cancel(FREEZE, null);

        assertThat(f.getStatus()).isEqualTo("cancelled");
    }

    @Test
    @DisplayName("a rejected freeze cannot be cancelled")
    void cancelRejectedRejected() {
        given(freezeRepository.findByTenantIdAndId(TENANT, FREEZE))
                .willReturn(Optional.of(freeze("rejected")));

        assertThatThrownBy(() -> service.cancel(FREEZE, null))
                .isInstanceOf(StateConflictException.class);
    }
}
