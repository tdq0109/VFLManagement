package vn.vfl.crm.service.membership.apply;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import vn.vfl.crm.dto.membership.EligibilityResponse;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipChange;
import vn.vfl.crm.entity.membership.MembershipChangeRequest;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.PolicyViolationException;
import vn.vfl.crm.exception.StateConflictException;
import vn.vfl.crm.repository.MembershipChangeRepository;
import vn.vfl.crm.repository.MembershipRepository;
import vn.vfl.crm.repository.SqlHelperRepository;
import vn.vfl.crm.repository.UserRepository;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.membership.eligibility.ConditionCode;
import vn.vfl.crm.service.membership.eligibility.MembershipEligibilityService;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * BE-10A: the two handlers themselves — extension and free activation.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ApplyHandlersTest {

    private static final Long TENANT = 1L;
    private static final Long BRANCH = 7L;
    private static final Long MEMBERSHIP = 1001L;
    private static final OffsetDateTime NOW =
            OffsetDateTime.of(2026, 9, 18, 12, 0, 0, 0, ZoneOffset.ofHours(7));
    private static final OffsetDateTime VALID_UNTIL =
            OffsetDateTime.of(2027, 2, 1, 0, 0, 0, 0, ZoneOffset.ofHours(7));

    @Mock private MembershipRepository membershipRepository;
    @Mock private MembershipChangeRepository membershipChangeRepository;
    @Mock private UserRepository userRepository;
    @Mock private MembershipEligibilityService eligibilityService;
    @Mock private SqlHelperRepository sqlHelperRepository;

    private ExtensionApplyHandler extensionHandler;
    private FreeActivationApplyHandler freeHandler;
    private TenantUserPrincipal principal;

    @BeforeEach
    void setUp() {
        extensionHandler = new ExtensionApplyHandler(membershipRepository,
                membershipChangeRepository, userRepository);
        freeHandler = new FreeActivationApplyHandler(membershipRepository,
                membershipChangeRepository, userRepository, eligibilityService, sqlHelperRepository);

        principal = new TenantUserPrincipal(77L, "m@vfl.vn", "x", true,
                List.of(new TenantUserPrincipal.TenantInfo(TENANT, "VFL", "VFL")),
                TENANT, "VFL", Set.of("LEADER"), Set.of(), Map.of(BRANCH, Set.of("LEADER")));

        given(userRepository.getReferenceById(anyLong()))
                .willAnswer(i -> User.builder().id(i.getArgument(0)).build());
        given(membershipChangeRepository.save(any(MembershipChange.class)))
                .willAnswer(i -> {
                    MembershipChange c = i.getArgument(0);
                    if (c.getId() == null) {
                        c.setId(7001L);
                    }
                    return c;
                });
        given(membershipRepository.save(any(Membership.class))).willAnswer(i -> i.getArgument(0));
        given(sqlHelperRepository.functionExists(anyString())).willReturn(false);
        given(eligibilityService.evaluate(any(), any(), any(), any()))
                .willReturn(new MembershipEligibilityService.EligibilityResult(false, List.of()));
    }

    // ── fixtures ────────────────────────────────────────────────────────

    private Tenant tenant() {
        Tenant t = new Tenant();
        t.setId(TENANT);
        return t;
    }

    private Membership membership(String status, BigDecimal gross, int durationMonths,
                                  String orderStatus) {
        Branch branch = new Branch();
        branch.setId(BRANCH);
        Order order = Order.builder().id(300L).tenant(tenant()).branch(branch)
                .status(orderStatus).build();
        ProductVersion pv = ProductVersion.builder().id(40L).tenant(tenant())
                .durationMonths(durationMonths).durationDays(0).build();
        OrderItem item = OrderItem.builder().id(500L).tenant(tenant()).order(order)
                .productVersion(pv).grossAmount(gross).netAmount(gross).isGift(false)
                .bonusMonths(0).bonusDays(0).build();
        return Membership.builder().id(MEMBERSHIP).tenant(tenant()).orderItem(item)
                .membershipNo("MEM-001042").status(status)
                .validUntil("active".equals(status) ? VALID_UNTIL : null)
                .updatedAt(NOW.minusDays(1)).build();
    }

    private ApplyContext context(Membership membership, String type,
                                 OffsetDateTime proposedValidUntil) {
        MembershipChangeRequest request = MembershipChangeRequest.builder()
                .id(300L).tenant(tenant()).membership(membership)
                .requestType(type).status("approved")
                .requestedBy(User.builder().id(99L).build())
                .decidedBy(User.builder().id(77L).build())
                .proposedValidUntil(proposedValidUntil)
                .reason("Ly do").idempotencyKey("key:300").build();
        return new ApplyContext(principal, request, membership, NOW);
    }

    private void eligibilityAllOk() {
        given(eligibilityService.evaluate(any(), any(), any(), any()))
                .willReturn(new MembershipEligibilityService.EligibilityResult(true, List.of()));
    }

    private void eligibilityFails(String... codes) {
        List<EligibilityResponse.Condition> conditions = java.util.Arrays.stream(codes)
                .map(code -> EligibilityResponse.Condition.builder()
                        .code(code).met(false).detail("x").build())
                .map(c -> (EligibilityResponse.Condition) c)
                .toList();
        given(eligibilityService.evaluate(any(), any(), any(), any()))
                .willReturn(new MembershipEligibilityService.EligibilityResult(false, conditions));
    }

    // ═══════════════════════════════════════════════════════════════════
    // Extension
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("extension moves valid_until and records the change as its source")
    void extensionMovesValidUntil() {
        Membership m = membership("active", new BigDecimal("10000000"), 12, "confirmed");
        OffsetDateTime proposed = VALID_UNTIL.plusMonths(3);

        ApplyResult result = extensionHandler.apply(context(m, "extension", proposed));

        assertThat(m.getValidUntil()).isEqualTo(proposed);

        ArgumentCaptor<MembershipChange> change = ArgumentCaptor.forClass(MembershipChange.class);
        verify(membershipChangeRepository).save(change.capture());
        assertThat(change.getValue().getChangeType()).isEqualTo("extension");
        assertThat(change.getValue().getOldValidUntil()).isEqualTo(VALID_UNTIL);
        assertThat(change.getValue().getNewValidUntil()).isEqualTo(proposed);
        assertThat(change.getValue().getAppliedAt()).isEqualTo(NOW);
        // The client's key travels onto the change row, so a retried apply collides on
        // (tenant_id, idempotency_key) instead of writing a second change.
        assertThat(change.getValue().getIdempotencyKey()).isEqualTo("key:300");
        assertThat(result.change()).isSameAs(change.getValue());
    }

    @Test
    @DisplayName("extension never creates a second package — that is renewal, not extension")
    void extensionDoesNotCreateANewPackage() {
        Membership m = membership("active", new BigDecimal("10000000"), 12, "confirmed");

        extensionHandler.apply(context(m, "extension", VALID_UNTIL.plusMonths(3)));

        ArgumentCaptor<Membership> saved = ArgumentCaptor.forClass(Membership.class);
        verify(membershipRepository).save(saved.capture());
        // The same package, updated in place.
        assertThat(saved.getValue().getId()).isEqualTo(MEMBERSHIP);
        assertThat(saved.getAllValues()).hasSize(1);
        assertThat(m.getPreviousMembership()).isNull();
        assertThat(m.getInstanceNo()).isNull();
    }

    @Test
    @DisplayName("an extension that moves the date backwards is refused")
    void extensionMustMoveForward() {
        Membership m = membership("active", new BigDecimal("10000000"), 12, "confirmed");

        assertThatThrownBy(() -> extensionHandler.apply(
                context(m, "extension", VALID_UNTIL.minusDays(1))))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("EXTENSION_NOT_FORWARD");
        assertThat(m.getValidUntil()).isEqualTo(VALID_UNTIL);
        verify(membershipChangeRepository, never()).save(any());
    }

    @Test
    @DisplayName("extending a package that was never activated is refused")
    void extensionNeedsAnExistingValidity() {
        Membership m = membership("pending", new BigDecimal("10000000"), 12, "confirmed");

        assertThatThrownBy(() -> extensionHandler.apply(
                context(m, "extension", VALID_UNTIL.plusMonths(3))))
                .isInstanceOf(StateConflictException.class);
        verify(membershipChangeRepository, never()).save(any());
    }

    @Test
    @DisplayName("an extension request with no target date is refused")
    void extensionNeedsATargetDate() {
        Membership m = membership("active", new BigDecimal("10000000"), 12, "confirmed");

        assertThatThrownBy(() -> extensionHandler.apply(context(m, "extension", null)))
                .isInstanceOf(PolicyViolationException.class);
    }

    // ═══════════════════════════════════════════════════════════════════
    // Free activation
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("free activation activates the package and records an activation change")
    void freeActivationActivates() {
        eligibilityAllOk();
        Membership m = membership("pending", BigDecimal.ZERO, 12, "confirmed");

        ApplyResult result = freeHandler.apply(context(m, "free_activation", null));

        assertThat(m.getStatus()).isEqualTo("active");
        assertThat(m.getActivatedAt()).isEqualTo(NOW);
        assertThat(m.getValidFrom()).isEqualTo(NOW);
        assertThat(m.getValidUntil()).isEqualTo(NOW.plusMonths(12));

        ArgumentCaptor<MembershipChange> change = ArgumentCaptor.forClass(MembershipChange.class);
        verify(membershipChangeRepository).save(change.capture());
        assertThat(change.getValue().getChangeType()).isEqualTo("activation");
        assertThat(result.change()).isNotNull();
    }

    @Test
    @DisplayName("free activation creates no payment, allocation or receipt")
    void freeActivationCreatesNoFakeReceipt() {
        eligibilityAllOk();
        Membership m = membership("pending", BigDecimal.ZERO, 12, "confirmed");

        freeHandler.apply(context(m, "free_activation", null));

        // The handler has no payment repository at all — there is nothing it could write.
        // What it does write is exactly one change row and the package.
        verify(membershipChangeRepository).save(any(MembershipChange.class));
        verify(membershipRepository).save(any(Membership.class));
    }

    @Test
    @DisplayName("a package that actually costs money cannot be free-activated")
    void paidPackageCannotBeFreeActivated() {
        eligibilityAllOk();
        Membership m = membership("pending", new BigDecimal("10000000"), 12, "confirmed");

        assertThatThrownBy(() -> freeHandler.apply(context(m, "free_activation", null)))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("NOT_A_FREE_SALE");
        assertThat(m.getStatus()).isEqualTo("pending");
        verify(membershipChangeRepository, never()).save(any());
    }

    @Test
    @DisplayName("the free sale must sit on a confirmed order")
    void freeActivationNeedsConfirmedOrder() {
        eligibilityAllOk();
        Membership m = membership("pending", BigDecimal.ZERO, 12, "draft");

        assertThatThrownBy(() -> freeHandler.apply(context(m, "free_activation", null)))
                .isInstanceOf(StateConflictException.class)
                .extracting(e -> ((StateConflictException) e).getCode())
                .isEqualTo("ORDER_NOT_CONFIRMED");
    }

    @Test
    @DisplayName("approval waives the payment threshold and nothing else")
    void approvalWaivesOnlyMoney() {
        // Payment ratio and the P02-dependent conditions are waived...
        eligibilityFails(ConditionCode.PAYMENT_RATIO, ConditionCode.FREE_APPROVAL,
                ConditionCode.CONTRACT_SIGNED, ConditionCode.NO_DEBT_BLOCK,
                ConditionCode.START_DATE);
        Membership m = membership("pending", BigDecimal.ZERO, 12, "confirmed");

        freeHandler.apply(context(m, "free_activation", null));
        assertThat(m.getStatus()).isEqualTo("active");

        // ...but a blocked member profile still stops it.
        Membership m2 = membership("pending", BigDecimal.ZERO, 12, "confirmed");
        eligibilityFails(ConditionCode.PAYMENT_RATIO, ConditionCode.MEMBER_ACTIVE);

        assertThatThrownBy(() -> freeHandler.apply(context(m2, "free_activation", null)))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("NOT_READY");
        assertThat(m2.getStatus()).isEqualTo("pending");
    }

    @Test
    @DisplayName("a package that is not pending cannot be free-activated")
    void freeActivationNeedsPending() {
        eligibilityAllOk();
        Membership m = membership("active", BigDecimal.ZERO, 12, "confirmed");

        assertThatThrownBy(() -> freeHandler.apply(context(m, "free_activation", null)))
                .isInstanceOf(StateConflictException.class);
    }

    @Test
    @DisplayName("the lead win is reported as a follow-up, never written by the application")
    void leadWinIsDeferredToSql() {
        eligibilityAllOk();
        Membership m = membership("pending", BigDecimal.ZERO, 12, "confirmed");

        ApplyResult result = freeHandler.apply(context(m, "free_activation", null));

        assertThat(result.followUps()).hasSize(1);
        assertThat(result.followUps().get(0)).contains("crm_record_free_activation_win");
        // The application never calls it mid-transaction: the helper requires status='applied',
        // which the dispatcher only sets after the handler returns.
        verify(sqlHelperRepository, never()).recordFreeActivationWin(anyLong(), anyLong());
    }

    @Test
    @DisplayName("a zero-duration free package is refused rather than activated to expire at once")
    void freeActivationNeedsDuration() {
        eligibilityAllOk();
        Membership m = membership("pending", BigDecimal.ZERO, 0, "confirmed");
        m.getOrderItem().getProductVersion().setDurationMonths(0);
        m.getOrderItem().getProductVersion().setDurationDays(0);

        assertThatThrownBy(() -> freeHandler.apply(context(m, "free_activation", null)))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("DURATION_UNDEFINED");
    }

    @Test
    @DisplayName("handlers declare the type they own")
    void handlersDeclareTheirType() {
        assertThat(extensionHandler.requestType()).isEqualTo("extension");
        assertThat(freeHandler.requestType()).isEqualTo("free_activation");
    }
}
