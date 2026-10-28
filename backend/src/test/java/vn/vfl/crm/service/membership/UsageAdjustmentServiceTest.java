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
import vn.vfl.crm.dto.membership.UsageAdjustmentRequest;
import vn.vfl.crm.dto.membership.UsageLedgerEntryResponse;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipEntitlement;
import vn.vfl.crm.entity.membership.UsageLedger;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.*;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.*;

/**
 * BE-07: manual usage adjustment against an append-only ledger.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class UsageAdjustmentServiceTest {

    private static final Long TENANT = 1L;
    private static final Long BRANCH = 7L;
    private static final Long MEMBERSHIP = 1001L;
    private static final Long ENTITLEMENT = 3001L;
    private static final OffsetDateTime VERSION =
            OffsetDateTime.of(2026, 9, 18, 10, 0, 0, 0, ZoneOffset.ofHours(7));

    @Mock private MembershipRepository membershipRepository;
    @Mock private MembershipEntitlementRepository entitlementRepository;
    @Mock private UsageLedgerRepository usageLedgerRepository;
    @Mock private BookingRepository bookingRepository;
    @Mock private PermissionEvaluator permissionEvaluator;
    @Mock private AuditService auditService;

    private UsageAdjustmentService service;

    @BeforeEach
    void setUp() {
        service = new UsageAdjustmentService(membershipRepository, entitlementRepository,
                usageLedgerRepository, bookingRepository, permissionEvaluator, auditService);

        TenantUserPrincipal principal = new TenantUserPrincipal(
                99L, "manager@vfl.vn", "x", true,
                List.of(new TenantUserPrincipal.TenantInfo(TENANT, "VFL", "VFL")),
                TENANT, "VFL", Set.of("LEADER"), Set.of(), Map.of(BRANCH, Set.of("LEADER")));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));

        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP))
                .willReturn(Optional.of(membership()));
        given(entitlementRepository.findById(ENTITLEMENT)).willReturn(Optional.of(entitlement(false)));
        given(usageLedgerRepository.findByTenantIdAndIdempotencyKey(anyLong(), anyString()))
                .willReturn(Optional.empty());
        given(usageLedgerRepository.balanceForEntitlement(TENANT, ENTITLEMENT)).willReturn(10);
        given(bookingRepository.reservedUnitsForEntitlement(TENANT, ENTITLEMENT)).willReturn(0);
        given(usageLedgerRepository.save(any(UsageLedger.class))).willAnswer(i -> {
            UsageLedger l = i.getArgument(0);
            if (l.getId() == null) {
                l.setId(9001L);
            }
            return l;
        });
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

    private Membership membership() {
        Branch branch = new Branch();
        branch.setId(BRANCH);
        Order order = Order.builder().id(300L).tenant(tenant()).branch(branch).status("confirmed").build();
        OrderItem item = OrderItem.builder().id(500L).tenant(tenant()).order(order).build();
        return Membership.builder().id(MEMBERSHIP).tenant(tenant()).orderItem(item)
                .status("active").build();
    }

    private MembershipEntitlement entitlement(boolean unlimited) {
        return MembershipEntitlement.builder().id(ENTITLEMENT).tenant(tenant())
                .membership(membership()).usageKind("pt").isUnlimited(unlimited)
                .initialUnitsSnapshot(12).unitsPerUse(1).updatedAt(VERSION).build();
    }

    private UsageAdjustmentRequest request(int delta) {
        return UsageAdjustmentRequest.builder()
                .entitlementId(ENTITLEMENT).deltaUnits(delta)
                .reason("Bù buổi do PT huỷ").idempotencyKey("adj:1001:abc-123")
                .source("Ticket CS-4417").build();
    }

    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("an adjustment appends one ledger row and updates nothing")
    void adjustmentIsAppendOnly() {
        UsageLedgerEntryResponse response = service.adjust(MEMBERSHIP, request(2));

        ArgumentCaptor<UsageLedger> saved = ArgumentCaptor.forClass(UsageLedger.class);
        verify(usageLedgerRepository).save(saved.capture());
        assertThat(saved.getValue().getEntryType()).isEqualTo("adjustment");
        assertThat(saved.getValue().getDeltaUnits()).isEqualTo(2);
        assertThat(response.getEntryType()).isEqualTo("adjustment");

        // Nothing existing is mutated or removed.
        verify(usageLedgerRepository, never()).delete(any());
        verify(usageLedgerRepository, never()).deleteById(any());
        verify(entitlementRepository, never()).save(any());
    }

    @Test
    @DisplayName("reason and source are both recorded on the entry")
    void reasonAndSourceRecorded() {
        service.adjust(MEMBERSHIP, request(2));

        ArgumentCaptor<UsageLedger> saved = ArgumentCaptor.forClass(UsageLedger.class);
        verify(usageLedgerRepository).save(saved.capture());
        assertThat(saved.getValue().getReason())
                .contains("Bù buổi do PT huỷ").contains("Ticket CS-4417");
    }

    @Test
    @DisplayName("adjusting usage needs its own permission — reading a balance is not enough")
    void adjustmentNeedsItsOwnPermission() {
        willThrow(new InsufficientScopeException(UsageAdjustmentService.PERM_USAGE_ADJUST, BRANCH))
                .given(permissionEvaluator)
                .requirePermission(any(), eq(UsageAdjustmentService.PERM_USAGE_ADJUST), eq(BRANCH));

        assertThatThrownBy(() -> service.adjust(MEMBERSHIP, request(2)))
                .isInstanceOf(InsufficientScopeException.class);
        verify(usageLedgerRepository, never()).save(any());
    }

    @Test
    @DisplayName("an entitlement belonging to another package cannot be adjusted through this one")
    void entitlementMustBelongToThisPackage() {
        MembershipEntitlement foreign = entitlement(false);
        foreign.setMembership(Membership.builder().id(9999L).tenant(tenant()).build());
        given(entitlementRepository.findById(ENTITLEMENT)).willReturn(Optional.of(foreign));

        assertThatThrownBy(() -> service.adjust(MEMBERSHIP, request(2)))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(usageLedgerRepository, never()).save(any());
    }

    @Test
    @DisplayName("an entitlement from another tenant is not found")
    void entitlementFromAnotherTenantRejected() {
        Tenant other = new Tenant();
        other.setId(2L);
        MembershipEntitlement foreign = entitlement(false);
        foreign.setTenant(other);
        given(entitlementRepository.findById(ENTITLEMENT)).willReturn(Optional.of(foreign));

        assertThatThrownBy(() -> service.adjust(MEMBERSHIP, request(2)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("a zero delta is rejected — ck_usage_ledger_1 forbids it and it says nothing")
    void zeroDeltaRejected() {
        assertThatThrownBy(() -> service.adjust(MEMBERSHIP, request(0)))
                .isInstanceOf(FieldValidationException.class);
        verify(usageLedgerRepository, never()).save(any());
    }

    @Test
    @DisplayName("an unlimited entitlement has no balance to adjust")
    void unlimitedRejected() {
        given(entitlementRepository.findById(ENTITLEMENT)).willReturn(Optional.of(entitlement(true)));

        assertThatThrownBy(() -> service.adjust(MEMBERSHIP, request(-1)))
                .isInstanceOf(StateConflictException.class);
    }

    // ── Balance floor ───────────────────────────────────────────────────

    @Test
    @DisplayName("a negative adjustment may not drive the available balance below zero")
    void cannotGoNegative() {
        given(usageLedgerRepository.balanceForEntitlement(TENANT, ENTITLEMENT)).willReturn(3);

        assertThatThrownBy(() -> service.adjust(MEMBERSHIP, request(-5)))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("INSUFFICIENT_UNITS");
        verify(usageLedgerRepository, never()).save(any());
    }

    @Test
    @DisplayName("units held by open bookings are spoken for and raise the floor")
    void reservedUnitsRaiseTheFloor() {
        given(usageLedgerRepository.balanceForEntitlement(TENANT, ENTITLEMENT)).willReturn(5);
        given(bookingRepository.reservedUnitsForEntitlement(TENANT, ENTITLEMENT)).willReturn(4);

        // Balance 5, but 4 are reserved by open bookings: only 1 is really free.
        assertThatThrownBy(() -> service.adjust(MEMBERSHIP, request(-2)))
                .isInstanceOf(PolicyViolationException.class);

        service.adjust(MEMBERSHIP, request(-1));
        verify(usageLedgerRepository).save(any(UsageLedger.class));
    }

    @Test
    @DisplayName("the entitlement is locked before the balance is read")
    void lockPrecedesBalanceRead() {
        service.adjust(MEMBERSHIP, request(-1));

        // Otherwise two concurrent adjustments both read the same balance and both fit.
        var order = inOrder(usageLedgerRepository);
        order.verify(usageLedgerRepository).lockEntitlementUsage(anyInt(), eq(ENTITLEMENT));
        order.verify(usageLedgerRepository).balanceForEntitlement(TENANT, ENTITLEMENT);
    }

    // ── Idempotency ─────────────────────────────────────────────────────

    @Test
    @DisplayName("a retry with the same key returns the existing entry and writes nothing")
    void retryReturnsExistingEntry() {
        UsageLedger already = UsageLedger.builder().id(9000L).tenant(tenant())
                .entitlement(entitlement(false)).entryType("adjustment").deltaUnits(2)
                .idempotencyKey("adj:1001:abc-123").build();
        given(usageLedgerRepository.findByTenantIdAndIdempotencyKey(TENANT, "adj:1001:abc-123"))
                .willReturn(Optional.of(already));

        UsageLedgerEntryResponse response = service.adjust(MEMBERSHIP, request(2));

        assertThat(response.getId()).isEqualTo("9000");
        verify(usageLedgerRepository, never()).save(any());
    }

    @Test
    @DisplayName("the same key with a different delta is a 409, not a second entry")
    void sameKeyDifferentPayloadIsConflict() {
        UsageLedger already = UsageLedger.builder().id(9000L).tenant(tenant())
                .entitlement(entitlement(false)).entryType("adjustment").deltaUnits(2)
                .idempotencyKey("adj:1001:abc-123").build();
        given(usageLedgerRepository.findByTenantIdAndIdempotencyKey(TENANT, "adj:1001:abc-123"))
                .willReturn(Optional.of(already));

        assertThatThrownBy(() -> service.adjust(MEMBERSHIP, request(5)))
                .isInstanceOf(IdempotencyConflictException.class);
        verify(usageLedgerRepository, never()).save(any());
    }

    @Test
    @DisplayName("a stale expectedVersion is rejected")
    void staleVersionRejected() {
        UsageAdjustmentRequest req = request(2);
        req.setExpectedVersion(VERSION.minusHours(1));

        assertThatThrownBy(() -> service.adjust(MEMBERSHIP, req))
                .isInstanceOf(StaleVersionException.class);
        verify(usageLedgerRepository, never()).save(any());
    }

    // ── Reversal ────────────────────────────────────────────────────────

    @Test
    @DisplayName("a reversal points at the entry it corrects and is typed as a reversal")
    void reversalLinksToOriginal() {
        UsageLedger original = UsageLedger.builder().id(8000L).tenant(tenant())
                .entitlement(entitlement(false)).entryType("consume").deltaUnits(-2).build();
        given(usageLedgerRepository.findById(8000L)).willReturn(Optional.of(original));
        given(usageLedgerRepository.existsByTenantIdAndReversesEntryId(TENANT, 8000L)).willReturn(false);

        UsageAdjustmentRequest req = request(2);
        req.setReversesEntryId(8000L);

        UsageLedgerEntryResponse response = service.adjust(MEMBERSHIP, req);

        assertThat(response.getEntryType()).isEqualTo("reversal");
        assertThat(response.getReversesEntryId()).isEqualTo("8000");
        // The original row is untouched — the correction is a new row.
        assertThat(original.getDeltaUnits()).isEqualTo(-2);
    }

    @Test
    @DisplayName("a reversal must exactly undo the original amount")
    void reversalMustMatchAmount() {
        UsageLedger original = UsageLedger.builder().id(8000L).tenant(tenant())
                .entitlement(entitlement(false)).entryType("consume").deltaUnits(-2).build();
        given(usageLedgerRepository.findById(8000L)).willReturn(Optional.of(original));

        UsageAdjustmentRequest req = request(5); // should be +2
        req.setReversesEntryId(8000L);

        assertThatThrownBy(() -> service.adjust(MEMBERSHIP, req))
                .isInstanceOf(FieldValidationException.class);
        verify(usageLedgerRepository, never()).save(any());
    }

    @Test
    @DisplayName("an entry cannot be reversed twice")
    void doubleReversalRejected() {
        UsageLedger original = UsageLedger.builder().id(8000L).tenant(tenant())
                .entitlement(entitlement(false)).entryType("consume").deltaUnits(-2).build();
        given(usageLedgerRepository.findById(8000L)).willReturn(Optional.of(original));
        given(usageLedgerRepository.existsByTenantIdAndReversesEntryId(TENANT, 8000L)).willReturn(true);

        UsageAdjustmentRequest req = request(2);
        req.setReversesEntryId(8000L);

        assertThatThrownBy(() -> service.adjust(MEMBERSHIP, req))
                .isInstanceOf(StateConflictException.class)
                .extracting(e -> ((StateConflictException) e).getCode())
                .isEqualTo("ALREADY_REVERSED");
    }

    @Test
    @DisplayName("reversing an entry from a different entitlement is not found")
    void reversalAcrossEntitlementsRejected() {
        MembershipEntitlement otherEntitlement = entitlement(false);
        otherEntitlement.setId(4444L);
        UsageLedger foreign = UsageLedger.builder().id(8000L).tenant(tenant())
                .entitlement(otherEntitlement).entryType("consume").deltaUnits(-2).build();
        given(usageLedgerRepository.findById(8000L)).willReturn(Optional.of(foreign));

        UsageAdjustmentRequest req = request(2);
        req.setReversesEntryId(8000L);

        assertThatThrownBy(() -> service.adjust(MEMBERSHIP, req))
                .isInstanceOf(ResourceNotFoundException.class);
    }
}
