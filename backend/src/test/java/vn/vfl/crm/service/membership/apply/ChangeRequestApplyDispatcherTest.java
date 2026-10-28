package vn.vfl.crm.service.membership.apply;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipChange;
import vn.vfl.crm.entity.membership.MembershipChangeRequest;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.*;
import vn.vfl.crm.repository.MembershipChangeRequestRepository;
import vn.vfl.crm.repository.MembershipRepository;
import vn.vfl.crm.repository.SqlHelperRepository;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.membership.MembershipDtoMapper;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.*;

/**
 * BE-10A: the shared apply dispatcher.
 *
 * <p>Everything common to every request type lives here, so these tests are the ones BE-10B/C/D
 * inherit: permission, locking, preconditions, the single transition to applied.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ChangeRequestApplyDispatcherTest {

    private static final Long TENANT = 1L;
    private static final Long BRANCH = 7L;
    private static final Long MEMBERSHIP = 1001L;
    private static final Long REQUEST = 300L;
    private static final OffsetDateTime PKG_VERSION =
            OffsetDateTime.of(2026, 9, 1, 10, 0, 0, 0, ZoneOffset.ofHours(7));

    @Mock private MembershipChangeRequestRepository changeRequestRepository;

    @Mock private vn.vfl.crm.service.sales.PhiYeuCauService phiYeuCau;
    @Mock private MembershipRepository membershipRepository;
    @Mock private SqlHelperRepository sqlHelperRepository;
    @Mock private PermissionEvaluator permissionEvaluator;
    @Mock private AuditService auditService;

    private RequestApplicabilityGuard guard;
    private ChangeRequestApplyDispatcher dispatcher;
    private RecordingHandler handler;

    /** A stand-in handler, so these tests exercise the dispatcher and not a real mutation. */
    static final class RecordingHandler implements ChangeRequestApplyHandler {
        final AtomicInteger calls = new AtomicInteger();
        MembershipChange toReturn = MembershipChange.builder().id(7001L).build();
        RuntimeException toThrow;

        @Override public String requestType() {
            return "extension";
        }

        @Override public ApplyResult apply(ApplyContext context) {
            calls.incrementAndGet();
            if (toThrow != null) {
                throw toThrow;
            }
            return toReturn == null ? null : ApplyResult.of(toReturn);
        }
    }

    @org.mockito.Mock private vn.vfl.crm.service.sales.contract.phuluc.ContractAddendumService addendumService;

    @BeforeEach
    void setUp() {
        guard = new RequestApplicabilityGuard(sqlHelperRepository, changeRequestRepository,
                membershipRepository);
        handler = new RecordingHandler();
        dispatcher = new ChangeRequestApplyDispatcher(List.of(handler), guard,
                changeRequestRepository, permissionEvaluator, auditService,
                new MembershipDtoMapper(), addendumService);
        // Đợt F: đơn phí theo yêu cầu — mock mặc định = không có đơn phí, kiểm qua.
        org.springframework.test.util.ReflectionTestUtils.setField(dispatcher, "phiYeuCau", phiYeuCau);

        TenantUserPrincipal principal = new TenantUserPrincipal(
                77L, "manager@vfl.vn", "x", true,
                List.of(new TenantUserPrincipal.TenantInfo(TENANT, "VFL", "VFL")),
                TENANT, "VFL", Set.of("LEADER"), Set.of(), Map.of(BRANCH, Set.of("LEADER")));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));

        given(sqlHelperRepository.functionExists(anyString())).willReturn(false); // SECTION B unapplied
        given(changeRequestRepository.save(any(MembershipChangeRequest.class)))
                .willAnswer(i -> i.getArgument(0));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private Tenant tenant() {
        Tenant t = new Tenant();
        t.setId(TENANT);
        return t;
    }

    private Membership membership(OffsetDateTime updatedAt) {
        Branch branch = new Branch();
        branch.setId(BRANCH);
        Order order = Order.builder().id(300L).tenant(tenant()).branch(branch).status("confirmed").build();
        OrderItem item = OrderItem.builder().id(500L).tenant(tenant()).order(order).build();
        return Membership.builder().id(MEMBERSHIP).tenant(tenant()).orderItem(item)
                .status("active").updatedAt(updatedAt).build();
    }

    private MembershipChangeRequest request(String status, OffsetDateTime effectiveAt,
                                            OffsetDateTime expectedPkgVersion) {
        return MembershipChangeRequest.builder().id(REQUEST).tenant(tenant())
                .membership(membership(PKG_VERSION))
                .requestType("extension").status(status)
                .requestedBy(User.builder().id(99L).build())
                .decidedBy(User.builder().id(77L).build())
                .effectiveAt(effectiveAt)
                .expectedMembershipUpdatedAt(expectedPkgVersion)
                .reason("Gia han").idempotencyKey("ext:1001:abc").build();
    }

    /** Wire the repositories so the guard finds a consistent, applicable request. */
    private MembershipChangeRequest ready() {
        MembershipChangeRequest cr = request("approved", PKG_VERSION.minusDays(1), PKG_VERSION);
        given(changeRequestRepository.findByTenantIdAndId(TENANT, REQUEST)).willReturn(Optional.of(cr));
        given(changeRequestRepository.lockByTenantIdAndId(TENANT, REQUEST)).willReturn(Optional.of(cr));
        given(membershipRepository.lockByTenantIdAndId(TENANT, MEMBERSHIP))
                .willReturn(Optional.of(cr.getMembership()));
        return cr;
    }

    // ═══════════════════════════════════════════════════════════════════
    // Happy path and the single transition
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("apply runs the handler and moves the request to applied, once")
    void appliesOnce() {
        MembershipChangeRequest cr = ready();

        var response = dispatcher.apply(REQUEST);

        assertThat(handler.calls.get()).isEqualTo(1);
        assertThat(cr.getStatus()).isEqualTo("applied");
        assertThat(cr.getAppliedAt()).isNotNull();
        assertThat(cr.getAppliedChange().getId()).isEqualTo(7001L);
        assertThat(response.getStatus()).isEqualTo("applied");
    }

    @Test
    @DisplayName("applied_change_id and applied_at are set together — ck_..._5 needs both")
    void appliedFieldsAreSetTogether() {
        MembershipChangeRequest cr = ready();

        dispatcher.apply(REQUEST);

        assertThat(cr.getAppliedChange()).isNotNull();
        assertThat(cr.getAppliedAt()).isNotNull();
    }

    @Test
    @DisplayName("a handler returning no change cannot mark the request applied")
    void noChangeMeansNotApplied() {
        MembershipChangeRequest cr = ready();
        handler.toReturn = null;

        assertThatThrownBy(() -> dispatcher.apply(REQUEST))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no membership change");
        assertThat(cr.getStatus()).isEqualTo("approved");
    }

    @Test
    @DisplayName("the handler and the dispatcher share one appliedAt instant")
    void oneInstantForTheWholeApplication() {
        MembershipChangeRequest cr = ready();
        var seen = new ArrayList<OffsetDateTime>();
        ChangeRequestApplyHandler capturing = new ChangeRequestApplyHandler() {
            @Override public String requestType() {
                return "extension";
            }
            @Override public ApplyResult apply(ApplyContext context) {
                seen.add(context.appliedAt());
                return ApplyResult.of(MembershipChange.builder().id(7001L).build());
            }
        };
        var local = new ChangeRequestApplyDispatcher(List.of(capturing), guard,
                changeRequestRepository, permissionEvaluator, auditService, new MembershipDtoMapper(), addendumService);
        org.springframework.test.util.ReflectionTestUtils.setField(local, "phiYeuCau", phiYeuCau);

        local.apply(REQUEST);

        assertThat(seen).hasSize(1);
        assertThat(cr.getAppliedAt()).isEqualTo(seen.get(0));
    }

    // ═══════════════════════════════════════════════════════════════════
    // Preconditions
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("an unapproved request cannot be applied")
    void unapprovedCannotBeApplied() {
        MembershipChangeRequest cr = request("requested", PKG_VERSION.minusDays(1), PKG_VERSION);
        given(changeRequestRepository.findByTenantIdAndId(TENANT, REQUEST)).willReturn(Optional.of(cr));
        given(changeRequestRepository.lockByTenantIdAndId(TENANT, REQUEST)).willReturn(Optional.of(cr));

        assertThatThrownBy(() -> dispatcher.apply(REQUEST))
                .isInstanceOf(StateConflictException.class)
                .extracting(e -> ((StateConflictException) e).getCode())
                .isEqualTo("CHANGE_REQUEST_NOT_APPROVED");
        assertThat(handler.calls.get()).isZero();
    }

    @Test
    @DisplayName("a request whose effective time has not arrived is refused")
    void notYetEffective() {
        MembershipChangeRequest cr = request("approved",
                OffsetDateTime.now().plusDays(7), PKG_VERSION);
        given(changeRequestRepository.findByTenantIdAndId(TENANT, REQUEST)).willReturn(Optional.of(cr));
        given(changeRequestRepository.lockByTenantIdAndId(TENANT, REQUEST)).willReturn(Optional.of(cr));

        assertThatThrownBy(() -> dispatcher.apply(REQUEST))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("NOT_YET_EFFECTIVE");
        assertThat(handler.calls.get()).isZero();
    }

    @Test
    @DisplayName("a package changed after approval is stale — the decision was about something else")
    void staleMembershipRefused() {
        MembershipChangeRequest cr = request("approved", PKG_VERSION.minusDays(1), PKG_VERSION);
        // The package moved after the request was raised.
        cr.getMembership().setUpdatedAt(PKG_VERSION.plusHours(3));
        given(changeRequestRepository.findByTenantIdAndId(TENANT, REQUEST)).willReturn(Optional.of(cr));
        given(changeRequestRepository.lockByTenantIdAndId(TENANT, REQUEST)).willReturn(Optional.of(cr));
        given(membershipRepository.lockByTenantIdAndId(TENANT, MEMBERSHIP))
                .willReturn(Optional.of(cr.getMembership()));

        assertThatThrownBy(() -> dispatcher.apply(REQUEST))
                .isInstanceOf(StaleVersionException.class);
        assertThat(handler.calls.get()).isZero();
        assertThat(cr.getStatus()).isEqualTo("approved");
    }

    @Test
    @DisplayName("applying needs its own permission, separate from approving")
    void applyNeedsItsOwnPermission() {
        ready();
        willThrow(new InsufficientScopeException(ChangeRequestApplyDispatcher.PERM_APPLY, BRANCH))
                .given(permissionEvaluator)
                .requirePermission(any(), eq(ChangeRequestApplyDispatcher.PERM_APPLY), any());

        assertThatThrownBy(() -> dispatcher.apply(REQUEST))
                .isInstanceOf(InsufficientScopeException.class);
        assertThat(handler.calls.get()).isZero();
    }

    @Test
    @DisplayName("a request from another tenant is not found")
    void otherTenantNotFound() {
        given(changeRequestRepository.findByTenantIdAndId(TENANT, REQUEST)).willReturn(Optional.empty());

        assertThatThrownBy(() -> dispatcher.apply(REQUEST))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    // ═══════════════════════════════════════════════════════════════════
    // Idempotency and race
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("applying an already-applied request is a no-op replay")
    void replayIsNoOp() {
        MembershipChangeRequest cr = request("applied", PKG_VERSION.minusDays(1), PKG_VERSION);
        cr.setAppliedAt(PKG_VERSION);
        given(changeRequestRepository.findByTenantIdAndId(TENANT, REQUEST)).willReturn(Optional.of(cr));

        dispatcher.apply(REQUEST);

        assertThat(handler.calls.get()).isZero();
        verify(changeRequestRepository, never()).save(any());
    }

    @Test
    @DisplayName("a request applied between the peek and the lock is not applied twice")
    void raceIsCaughtUnderTheLock() {
        MembershipChangeRequest peek = request("approved", PKG_VERSION.minusDays(1), PKG_VERSION);
        MembershipChangeRequest locked = request("applied", PKG_VERSION.minusDays(1), PKG_VERSION);
        locked.setAppliedAt(PKG_VERSION);

        // The unlocked read sees 'approved'; by the time the lock is granted, another
        // transaction has committed the application.
        given(changeRequestRepository.findByTenantIdAndId(TENANT, REQUEST)).willReturn(Optional.of(peek));
        given(changeRequestRepository.lockByTenantIdAndId(TENANT, REQUEST)).willReturn(Optional.of(locked));
        given(membershipRepository.lockByTenantIdAndId(TENANT, MEMBERSHIP))
                .willReturn(Optional.of(locked.getMembership()));

        dispatcher.apply(REQUEST);

        assertThat(handler.calls.get())
                .as("the second application must not run the handler")
                .isZero();
        verify(changeRequestRepository, never()).save(any());
    }

    @Test
    @DisplayName("the request is locked before the decisive status read")
    void lockPrecedesDecisiveRead() {
        ready();

        dispatcher.apply(REQUEST);

        // The unlocked peek only picks the branch and the handler; every decision that
        // matters happens after the request row is locked. Re-locking within the same
        // transaction is a no-op, hence atLeastOnce().
        var order = inOrder(changeRequestRepository, membershipRepository);
        order.verify(changeRequestRepository).findByTenantIdAndId(TENANT, REQUEST);
        order.verify(changeRequestRepository, atLeastOnce()).lockByTenantIdAndId(TENANT, REQUEST);
        order.verify(membershipRepository).lockByTenantIdAndId(TENANT, MEMBERSHIP);
    }

    @Test
    @DisplayName("a handler failure aborts the whole application — nothing is marked applied")
    void handlerFailureRollsBack() {
        MembershipChangeRequest cr = ready();
        handler.toThrow = new PolicyViolationException("EXTENSION_NOT_FORWARD", "sai ngày");

        assertThatThrownBy(() -> dispatcher.apply(REQUEST))
                .isInstanceOf(PolicyViolationException.class);

        assertThat(cr.getStatus()).isEqualTo("approved");
        assertThat(cr.getAppliedAt()).isNull();
        assertThat(cr.getAppliedChange()).isNull();
        verify(changeRequestRepository, never()).save(any());
    }

    // ═══════════════════════════════════════════════════════════════════
    // Handler registry
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("a type with no handler is refused, not reported as applied")
    void unsupportedTypeIsRefused() {
        MembershipChangeRequest cr = request("approved", PKG_VERSION.minusDays(1), PKG_VERSION);
        cr.setRequestType("upgrade"); // BE-10C, not registered anywhere yet
        given(changeRequestRepository.findByTenantIdAndId(TENANT, REQUEST)).willReturn(Optional.of(cr));

        assertThatThrownBy(() -> dispatcher.apply(REQUEST))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("APPLY_NOT_IMPLEMENTED");
        assertThat(cr.getStatus()).isEqualTo("approved");
    }

    @Test
    @DisplayName("two handlers for the same type is a startup failure, not a silent winner")
    void duplicateHandlersRejected() {
        assertThatThrownBy(() -> new ChangeRequestApplyDispatcher(
                List.of(new RecordingHandler(), new RecordingHandler()), guard,
                changeRequestRepository, permissionEvaluator, auditService, new MembershipDtoMapper(), addendumService))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Two apply handlers");
    }

    @Test
    @DisplayName("supportedTypes reports what is actually wired")
    void supportedTypesReflectsRegistry() {
        assertThat(dispatcher.supportedTypes()).containsExactly("extension");
    }

    // ═══════════════════════════════════════════════════════════════════
    // SQL / Java split
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("when the SQL assert helper exists the guard delegates instead of duplicating")
    void delegatesToSqlWhenPresent() {
        ready();
        given(sqlHelperRepository.functionExists(RequestApplicabilityGuard.SQL_ASSERT_FUNCTION))
                .willReturn(true);

        dispatcher.apply(REQUEST);

        verify(sqlHelperRepository).assertRequestApplicable(REQUEST);
    }

    @Test
    @DisplayName("when the helper is absent the guard asserts in Java and calls no function")
    void assertsInJavaWhenAbsent() {
        ready();

        dispatcher.apply(REQUEST);

        verify(sqlHelperRepository, never()).assertRequestApplicable(anyLong());
    }
}
