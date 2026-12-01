package vn.vfl.crm.service.membership.apply;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import vn.vfl.crm.entity.access.AccessToken;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.customer.CustomerBranch;
import vn.vfl.crm.entity.membership.*;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.PolicyViolationException;
import vn.vfl.crm.exception.StateConflictException;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.hoivien.MemberProvisioningService;
import vn.vfl.crm.service.membership.transfer.TransferPolicy;
import vn.vfl.crm.service.membership.transfer.TransferPolicyProvider;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

/**
 * BE-10B: transferring one seat on a package to another customer.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class TransferApplyHandlerTest {

    private static final Long TENANT = 1L;
    private static final Long BRANCH = 7L;
    private static final Long MEMBERSHIP = 1001L;
    private static final Long OUTGOING = 2001L;
    private static final Long OTHER_SEAT = 2002L;
    private static final Long OLD_CUSTOMER = 900L;
    private static final Long NEW_CUSTOMER = 901L;
    private static final OffsetDateTime NOW =
            OffsetDateTime.of(2026, 9, 18, 12, 0, 0, 0, ZoneOffset.ofHours(7));

    @Mock private MembershipParticipantRepository participantRepository;
    @Mock private MembershipChangeRepository membershipChangeRepository;
    @Mock private MembershipBranchAccessRepository branchAccessRepository;
    @Mock private CustomerBranchRepository customerBranchRepository;
    @Mock private AccessTokenRepository accessTokenRepository;
    @Mock private BookingRepository bookingRepository;
    @Mock private CustomerRepository customerRepository;
    @Mock private UserRepository userRepository;
    @Mock private MemberProvisioningService memberProvisioningService;
    @Mock private TransferPolicyProvider transferPolicyProvider;
    @Mock private vn.vfl.crm.repository.MembershipEntitlementRepository entitlementRepository;

    private TransferApplyHandler handler;
    private TenantUserPrincipal principal;

    @org.mockito.Mock private vn.vfl.crm.service.membership.transfer.NguoiNhanChuyenNhuong nguoiNhan;

    @BeforeEach
    void setUp() {
        handler = new TransferApplyHandler(participantRepository, membershipChangeRepository,
                branchAccessRepository, customerBranchRepository, accessTokenRepository,
                bookingRepository, customerRepository, userRepository, memberProvisioningService,
                transferPolicyProvider, nguoiNhan, new ObjectMapper(), entitlementRepository);

        principal = new TenantUserPrincipal(77L, "m@vfl.vn", "x", true,
                List.of(new TenantUserPrincipal.TenantInfo(TENANT, "VFL", "VFL")),
                TENANT, "VFL", Set.of("LEADER"), Set.of(), Map.of(BRANCH, Set.of("LEADER")));

        given(userRepository.getReferenceById(anyLong()))
                .willAnswer(i -> User.builder().id(i.getArgument(0)).build());
        given(customerRepository.findByTenantIdAndId(TENANT, NEW_CUSTOMER))
                .willReturn(Optional.of(customer(NEW_CUSTOMER)));
        given(participantRepository.findByTenantIdAndMembershipId(TENANT, MEMBERSHIP))
                .willReturn(List.of(participant(OUTGOING, OLD_CUSTOMER, NOW.minusMonths(6), null)));
        given(participantRepository.save(any(MembershipParticipant.class)))
                .willAnswer(i -> {
                    MembershipParticipant p = i.getArgument(0);
                    if (p.getId() == null) {
                        p.setId(2003L);
                    }
                    return p;
                });
        given(membershipChangeRepository.save(any(MembershipChange.class)))
                .willAnswer(i -> {
                    MembershipChange c = i.getArgument(0);
                    if (c.getId() == null) {
                        c.setId(7001L);
                    }
                    return c;
                });
        given(accessTokenRepository.findActiveByTenantIdAndParticipantId(anyLong(), anyLong(), any()))
                .willReturn(List.of());
        given(bookingRepository.countFutureForParticipant(anyLong(), anyLong(), any())).willReturn(0L);
        policy(false, TransferPolicy.FutureBookingHandling.BLOCK_TRANSFER, false);
    }

    // ── fixtures ────────────────────────────────────────────────────────

    private Tenant tenant() {
        Tenant t = new Tenant();
        t.setId(TENANT);
        return t;
    }

    private Customer customer(Long id) {
        return Customer.builder().id(id).tenant(tenant()).fullName("Khach " + id).build();
    }

    private MembershipParticipant participant(Long id, Long customerId,
                                              OffsetDateTime from, OffsetDateTime until) {
        return MembershipParticipant.builder().id(id).tenant(tenant())
                .customer(customer(customerId)).isBearer(false)
                .validFrom(from).validUntil(until).relationshipLabel("Chu the").build();
    }

    private Membership membership() {
        Branch branch = new Branch();
        branch.setId(BRANCH);
        Order order = Order.builder().id(300L).tenant(tenant()).branch(branch).status("confirmed").build();
        OrderItem item = OrderItem.builder().id(500L).tenant(tenant()).order(order).build();
        return Membership.builder().id(MEMBERSHIP).tenant(tenant()).orderItem(item)
                .status("active").validUntil(NOW.plusMonths(6)).build();
    }

    private ApplyContext context(String proposalJson, Long recipientId) {
        MembershipChangeRequest request = MembershipChangeRequest.builder()
                .id(300L).tenant(tenant()).membership(membership())
                .requestType("transfer").status("approved")
                .requestedBy(User.builder().id(99L).build())
                .decidedBy(User.builder().id(77L).build())
                .newCustomer(recipientId != null ? customer(recipientId) : null)
                .proposal(proposalJson)
                .reason("Chuyen nhuong cho nguoi than").idempotencyKey("trf:300").build();
        return new ApplyContext(principal, request, request.getMembership(), NOW);
    }

    private ApplyContext validContext() {
        return context("{\"oldParticipantId\":\"2001\"}", NEW_CUSTOMER);
    }

    private void policy(boolean sameBranch, TransferPolicy.FutureBookingHandling handling,
                        boolean fee) {
        given(transferPolicyProvider.forTenant(TENANT))
                .willReturn(Optional.of(new TransferPolicy(sameBranch, handling, fee)));
    }

    // ═══════════════════════════════════════════════════════════════════
    // Policy gate
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("transfer is refused while the policy is unconfigured")
    void unconfiguredPolicyRefuses() {
        given(transferPolicyProvider.forTenant(TENANT)).willReturn(Optional.empty());

        assertThatThrownBy(() -> handler.apply(validContext()))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("POLICY_NOT_CONFIGURED");
        verify(participantRepository, never()).save(any());
    }

    @Test
    @DisplayName("a fee-charging policy with no entered fee is refused, not applied for free")
    void feePolicyRefusedWhenNoFeeEntered() {
        // The fee is entered, not computed — so what blocks the apply is no longer "there is no
        // formula" but "nobody filled the box". Applying anyway would quietly waive the fee for
        // this customer, and nobody decided that.
        policy(false, TransferPolicy.FutureBookingHandling.BLOCK_TRANSFER, true);

        assertThatThrownBy(() -> handler.apply(validContext()))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("POLICY_NOT_CONFIGURED");
        verify(participantRepository, never()).save(any());
    }

    @Test
    @DisplayName("a fee-charging policy applies once the fee has been entered")
    void feePolicyAppliesWithEnteredFee() {
        policy(false, TransferPolicy.FutureBookingHandling.BLOCK_TRANSFER, true);
        ApplyContext ctx = validContext();
        ctx.request().setTransferFeeAmount(new java.math.BigDecimal("500000.00"));
        ctx.request().setTransferFeeReason("Phí chuyển nhượng theo biểu phí CLB");

        ApplyResult result = handler.apply(ctx);

        assertThat(result).isNotNull();
        verify(participantRepository, atLeastOnce()).save(any());
    }

    @Test
    @DisplayName("an entered fee of zero is a decision, and it applies")
    void feeZeroIsAnExplicitWaiver() {
        // 0 is not "unset": somebody chose to waive it. The DB check only demands a reason when
        // the amount is non-zero, so a free transfer stays one field away from a charged one.
        policy(false, TransferPolicy.FutureBookingHandling.BLOCK_TRANSFER, true);
        ApplyContext ctx = validContext();
        ctx.request().setTransferFeeAmount(java.math.BigDecimal.ZERO);

        assertThat(handler.apply(ctx)).isNotNull();
    }

    @Test
    @DisplayName("the entered fee lands in the change history, not only in the request")
    void feeIsRecordedInHistory() {
        policy(false, TransferPolicy.FutureBookingHandling.BLOCK_TRANSFER, true);
        ApplyContext ctx = validContext();
        ctx.request().setTransferFeeAmount(new java.math.BigDecimal("750000.00"));
        ctx.request().setTransferFeeReason("Khách yêu cầu chuyển sớm");

        handler.apply(ctx);

        ArgumentCaptor<MembershipChange> change = ArgumentCaptor.forClass(MembershipChange.class);
        verify(membershipChangeRepository).save(change.capture());
        // Người đọc lịch sử gói phải thấy lần chuyển này có thu tiền mà không phải mở bảng khác.
        assertThat(change.getValue().getReason())
                .contains("750000.00")
                .contains("Khách yêu cầu chuyển sớm");
    }

    // ═══════════════════════════════════════════════════════════════════
    // The transfer itself
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("the old seat is closed at the transfer moment and a new one opened")
    void seatIsHandedOver() {
        ApplyResult result = handler.apply(validContext());

        ArgumentCaptor<MembershipParticipant> saved =
                ArgumentCaptor.forClass(MembershipParticipant.class);
        verify(participantRepository, times(2)).save(saved.capture());

        MembershipParticipant closed = saved.getAllValues().get(0);
        MembershipParticipant opened = saved.getAllValues().get(1);

        assertThat(closed.getId()).isEqualTo(OUTGOING);
        assertThat(closed.getValidUntil()).isEqualTo(NOW);
        assertThat(opened.getCustomer().getId()).isEqualTo(NEW_CUSTOMER);
        assertThat(opened.getValidFrom()).isEqualTo(NOW);
        assertThat(opened.getValidUntil()).isNull();
        // The label travels with the seat.
        assertThat(opened.getRelationshipLabel()).isEqualTo("Chu the");

        assertThat(result.change().getChangeType()).isEqualTo("transfer");
        assertThat(result.change().getOldParticipant().getId()).isEqualTo(OUTGOING);
        assertThat(result.change().getNewParticipant().getCustomer().getId()).isEqualTo(NEW_CUSTOMER);
    }

    @Test
    @DisplayName("the old participant row is kept — history is not rewritten")
    void historyIsPreserved() {
        handler.apply(validContext());

        ArgumentCaptor<MembershipParticipant> saved =
                ArgumentCaptor.forClass(MembershipParticipant.class);
        verify(participantRepository, times(2)).save(saved.capture());

        MembershipParticipant closed = saved.getAllValues().get(0);
        // The row survives with its original customer; its usage and visits still point here.
        assertThat(closed.getCustomer().getId()).isEqualTo(OLD_CUSTOMER);
        assertThat(closed.getValidFrom()).isEqualTo(NOW.minusMonths(6));
        verify(participantRepository, never()).delete(any());
        verify(participantRepository, never()).deleteById(any());
    }

    @Test
    @DisplayName("only the named seat moves — a family package's other participants are untouched")
    void onlyTheNamedSeatMoves() {
        given(participantRepository.findByTenantIdAndMembershipId(TENANT, MEMBERSHIP))
                .willReturn(List.of(
                        participant(OUTGOING, OLD_CUSTOMER, NOW.minusMonths(6), null),
                        participant(OTHER_SEAT, 902L, NOW.minusMonths(6), null)));

        handler.apply(validContext());

        ArgumentCaptor<MembershipParticipant> saved =
                ArgumentCaptor.forClass(MembershipParticipant.class);
        verify(participantRepository, times(2)).save(saved.capture());
        assertThat(saved.getAllValues()).extracting(MembershipParticipant::getId)
                .as("the other seat is never written")
                .doesNotContain(OTHER_SEAT);
    }

    @Test
    @DisplayName("the recipient gets a member profile, reusing one if they already have it")
    void recipientGetsAMemberProfile() {
        handler.apply(validContext());

        verify(memberProvisioningService).ensureMemberForCustomer(NEW_CUSTOMER, BRANCH);
        verify(customerRepository, never()).save(any());
    }

    @Test
    @DisplayName("the outgoing participant's access tokens are revoked")
    void tokensAreRevoked() {
        AccessToken card = AccessToken.builder().id(1L).tenant(tenant()).tokenType("rfid").build();
        AccessToken qr = AccessToken.builder().id(2L).tenant(tenant()).tokenType("qr").build();
        given(accessTokenRepository.findActiveByTenantIdAndParticipantId(TENANT, OUTGOING, NOW))
                .willReturn(new ArrayList<>(List.of(card, qr)));

        ApplyResult result = handler.apply(validContext());

        assertThat(card.getRevokedAt()).isEqualTo(NOW);
        assertThat(qr.getRevokedAt()).isEqualTo(NOW);
        verify(accessTokenRepository).saveAll(anyList());
        assertThat(result.followUps()).anyMatch(f -> f.contains("token"));
    }

    // ═══════════════════════════════════════════════════════════════════
    // Validation
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("a participant from another package cannot be transferred through this one")
    void participantMustBelongToThePackage() {
        assertThatThrownBy(() -> handler.apply(context("{\"oldParticipantId\":\"9999\"}", NEW_CUSTOMER)))
                .isInstanceOf(StateConflictException.class)
                .extracting(e -> ((StateConflictException) e).getCode())
                .isEqualTo("TRANSFER_PARTICIPANT_NOT_ON_PACKAGE");
        verify(participantRepository, never()).save(any());
    }

    @Test
    @DisplayName("a seat that is already closed cannot be transferred again")
    void alreadyClosedSeatRefused() {
        given(participantRepository.findByTenantIdAndMembershipId(TENANT, MEMBERSHIP))
                .willReturn(List.of(participant(OUTGOING, OLD_CUSTOMER,
                        NOW.minusMonths(6), NOW.minusDays(1))));

        assertThatThrownBy(() -> handler.apply(validContext()))
                .isInstanceOf(StateConflictException.class)
                .extracting(e -> ((StateConflictException) e).getCode())
                .isEqualTo("TRANSFER_PARTICIPANT_ALREADY_CLOSED");
    }

    @Test
    @DisplayName("a recipient that no longer exists in the tenant is refused")
    void recipientMustExistInTenant() {
        given(customerRepository.findByTenantIdAndId(TENANT, NEW_CUSTOMER)).willReturn(Optional.empty());

        assertThatThrownBy(() -> handler.apply(validContext()))
                .isInstanceOf(StateConflictException.class)
                .extracting(e -> ((StateConflictException) e).getCode())
                .isEqualTo("TRANSFER_RECIPIENT_NOT_FOUND");
        verify(participantRepository, never()).save(any());
    }

    @Test
    @DisplayName("transferring to the person who already holds the seat is refused")
    void sameCustomerRefused() {
        given(customerRepository.findByTenantIdAndId(TENANT, OLD_CUSTOMER))
                .willReturn(Optional.of(customer(OLD_CUSTOMER)));

        assertThatThrownBy(() -> handler.apply(
                context("{\"oldParticipantId\":\"2001\"}", OLD_CUSTOMER)))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("TRANSFER_SAME_CUSTOMER");
    }

    @Test
    @DisplayName("a request with no named participant is refused")
    void missingSourceParticipantRefused() {
        assertThatThrownBy(() -> handler.apply(context("{}", NEW_CUSTOMER)))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("TRANSFER_NO_SOURCE_PARTICIPANT");
    }

    @Test
    @DisplayName("a request with no recipient is refused")
    void missingRecipientRefused() {
        assertThatThrownBy(() -> handler.apply(context("{\"oldParticipantId\":\"2001\"}", null)))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("TRANSFER_NO_RECIPIENT");
    }

    // ═══════════════════════════════════════════════════════════════════
    // Branch and bookings
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("when policy requires it, the recipient must belong to a branch the package covers")
    void recipientBranchChecked() {
        policy(true, TransferPolicy.FutureBookingHandling.BLOCK_TRANSFER, false);
        Branch covered = new Branch();
        covered.setId(BRANCH);
        given(branchAccessRepository.findByTenantIdAndMembershipId(TENANT, MEMBERSHIP))
                .willReturn(List.of(MembershipBranchAccess.builder()
                        .id(1L).tenant(tenant()).branch(covered).build()));
        given(customerBranchRepository.findByTenantIdAndCustomerId(TENANT, NEW_CUSTOMER))
                .willReturn(List.of());

        assertThatThrownBy(() -> handler.apply(validContext()))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("TRANSFER_RECIPIENT_BRANCH_MISMATCH");

        // With a live relation at a covered branch it goes through.
        CustomerBranch relation = new CustomerBranch();
        relation.setBranch(covered);
        given(customerBranchRepository.findByTenantIdAndCustomerId(TENANT, NEW_CUSTOMER))
                .willReturn(List.of(relation));
        handler.apply(validContext());
        verify(participantRepository, times(2)).save(any());
    }

    @Test
    @DisplayName("future bookings block the transfer when policy says so")
    void futureBookingsBlock() {
        policy(false, TransferPolicy.FutureBookingHandling.BLOCK_TRANSFER, false);
        given(bookingRepository.countFutureForParticipant(TENANT, OUTGOING, NOW)).willReturn(3L);

        assertThatThrownBy(() -> handler.apply(validContext()))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("TRANSFER_HAS_FUTURE_BOOKINGS");
        verify(participantRepository, never()).save(any());
    }

    @Test
    @DisplayName("LEAVE_WITH_OUTGOING transfers anyway and reports the bookings as a follow-up")
    void futureBookingsReportedWhenLeft() {
        policy(false, TransferPolicy.FutureBookingHandling.LEAVE_WITH_OUTGOING, false);
        given(bookingRepository.countFutureForParticipant(TENANT, OUTGOING, NOW)).willReturn(2L);

        ApplyResult result = handler.apply(validContext());

        assertThat(result.followUps()).anyMatch(f -> f.contains("2 future booking"));
        // Nothing is silently cancelled and no held unit is silently released.
        verify(bookingRepository, never()).save(any());
        verify(bookingRepository, never()).delete(any());
    }

    @Test
    @DisplayName("the handler declares the type it owns")
    void declaresType() {
        assertThat(handler.requestType()).isEqualTo("transfer");
    }
}
