package vn.vfl.crm.service.membership;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.membership.EntitlementResponse;
import vn.vfl.crm.dto.membership.ParticipantResponse;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.customer.Member;
import vn.vfl.crm.entity.membership.*;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.ServiceType;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.InsufficientScopeException;
import vn.vfl.crm.exception.ResourceNotFoundException;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.hoivien.MemberContactMasker;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

/**
 * BE-07: reading a package and its children.
 *
 * <p>The theme is that scope must reach the children, not stop at the package row, and that
 * a shared package must not be counted more than once.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MembershipPackageServiceTest {

    private static final Long TENANT = 1L;
    private static final Long BRANCH = 7L;
    private static final Long OTHER_BRANCH = 8L;
    private static final Long MEMBERSHIP = 1001L;
    private static final Long ENTITLEMENT = 3001L;

    @Mock private MembershipRepository membershipRepository;
    @Mock private MembershipParticipantRepository participantRepository;
    @Mock private MembershipEntitlementRepository entitlementRepository;
    @Mock private MembershipBranchAccessRepository branchAccessRepository;
    @Mock private MembershipStaffAssignmentRepository staffAssignmentRepository;
    @Mock private UsageLedgerRepository usageLedgerRepository;
    @Mock private BookingRepository bookingRepository;
    @Mock private MemberRepository memberRepository;
    @Mock private PermissionEvaluator permissionEvaluator;

    private MembershipPackageService service;

    @BeforeEach
    void setUp() {
        service = new MembershipPackageService(membershipRepository, participantRepository,
                entitlementRepository, branchAccessRepository, staffAssignmentRepository,
                usageLedgerRepository, bookingRepository, memberRepository, permissionEvaluator,
                new MemberContactMasker(permissionEvaluator), new MembershipDtoMapper());

        TenantUserPrincipal principal = new TenantUserPrincipal(
                99L, "cs@vfl.vn", "x", true,
                List.of(new TenantUserPrincipal.TenantInfo(TENANT, "VFL", "VFL")),
                TENANT, "VFL", Set.of("STAFF"), Set.of(), Map.of(BRANCH, Set.of("STAFF")));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));

        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP))
                .willReturn(Optional.of(membership(BRANCH)));
        given(permissionEvaluator.hasPermission(any(), eq("MEMBER_VIEW"), eq(BRANCH))).willReturn(true);
        given(staffAssignmentRepository.existsCurrentAssignment(anyLong(), anyLong(), anyLong()))
                .willReturn(false);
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

    private Membership membership(Long branchId) {
        Branch branch = new Branch();
        branch.setId(branchId);
        Order order = Order.builder().id(300L).tenant(tenant()).branch(branch)
                .customer(Customer.builder().id(900L).fullName("Khach").build())
                .status("confirmed").build();
        OrderItem item = OrderItem.builder().id(500L).tenant(tenant()).order(order)
                .descriptionSnapshot("Goi Gym").build();
        return Membership.builder().id(MEMBERSHIP).tenant(tenant()).orderItem(item)
                .membershipNo("MEM-001042").instanceNo(1).status("active").build();
    }

    private MembershipParticipant participant(Long id, String name) {
        return MembershipParticipant.builder().id(id).tenant(tenant())
                .customer(Customer.builder().id(900L + id).fullName(name).build())
                .isBearer(false).build();
    }

    private MembershipEntitlement entitlement(boolean unlimited) {
        ServiceType st = new ServiceType();
        st.setId(60L);
        st.setName("PT 1-1");
        return MembershipEntitlement.builder().id(ENTITLEMENT).tenant(tenant())
                .membership(membership(BRANCH)).serviceType(st).usageKind("pt")
                .isUnlimited(unlimited).initialUnitsSnapshot(12).unitsPerUse(1).build();
    }

    // ═══════════════════════════════════════════════════════════════════
    // Scope reaches the children
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("a package outside scope is 404, and its children are never read")
    void outOfScopePackageHidesChildren() {
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP))
                .willReturn(Optional.of(membership(OTHER_BRANCH)));

        assertThatThrownBy(() -> service.listParticipants(MEMBERSHIP))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.listEntitlements(MEMBERSHIP))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.listUsageHistory(MEMBERSHIP, PageRequest.of(0, 20)))
                .isInstanceOf(ResourceNotFoundException.class);

        verify(participantRepository, never()).findByTenantIdAndMembershipId(anyLong(), anyLong());
        verify(entitlementRepository, never()).findByTenantIdAndMembershipId(anyLong(), anyLong());
        verify(usageLedgerRepository, never()).findHistoryForMembership(anyLong(), anyLong(), any());
    }

    @Test
    @DisplayName("child queries are filtered by tenant AND by the parent package")
    void childQueriesCarryBothFilters() {
        given(participantRepository.findByTenantIdAndMembershipId(TENANT, MEMBERSHIP))
                .willReturn(List.of(participant(1L, "Nguyen Van An")));
        given(entitlementRepository.findByTenantIdAndMembershipId(TENANT, MEMBERSHIP))
                .willReturn(List.of(entitlement(false)));

        service.listParticipants(MEMBERSHIP);
        service.listEntitlements(MEMBERSHIP);

        verify(participantRepository).findByTenantIdAndMembershipId(TENANT, MEMBERSHIP);
        verify(entitlementRepository).findByTenantIdAndMembershipId(TENANT, MEMBERSHIP);
    }

    @Test
    @DisplayName("a package from another tenant is not found")
    void otherTenantNotFound() {
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.getDetail(MEMBERSHIP))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    // ═══════════════════════════════════════════════════════════════════
    // Shared packages are not duplicated
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("a shared package appears once in a member's list, not once per participant")
    void sharedPackageNotDuplicated() {
        Member member = Member.builder().id(50L).tenant(tenant())
                .customer(Customer.builder().id(900L).fullName("Khach").build())
                .homeBranch(branchOf(BRANCH)).status("active").build();
        given(memberRepository.findByTenantIdAndId(TENANT, 50L)).willReturn(Optional.of(member));
        // The repository query is DISTINCT, so even a package with three participants
        // comes back as a single row with a total of 1.
        given(membershipRepository.findForCustomer(eq(TENANT), eq(900L), any()))
                .willReturn(new PageImpl<>(List.of(membership(BRANCH)), PageRequest.of(0, 20), 1));

        var page = service.listForMember(50L, PageRequest.of(0, 20));

        assertThat(page.getContent()).hasSize(1);
        assertThat(page.getTotalElements()).isEqualTo(1);
    }

    private Branch branchOf(Long id) {
        Branch b = new Branch();
        b.setId(id);
        return b;
    }

    // ═══════════════════════════════════════════════════════════════════
    // Masking
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("participant names are masked without contact permission")
    void participantNamesMasked() {
        given(participantRepository.findByTenantIdAndMembershipId(TENANT, MEMBERSHIP))
                .willReturn(List.of(participant(1L, "Nguyen Van An")));

        List<ParticipantResponse> participants = service.listParticipants(MEMBERSHIP);

        assertThat(participants.get(0).getCustomerName()).isEqualTo("Nguyen V. A.");
        assertThat(participants.get(0).getContactMasked()).isTrue();
    }

    @Test
    @DisplayName("participant names are shown with contact permission")
    void participantNamesShown() {
        given(permissionEvaluator.hasPermission(any(),
                eq(MemberContactMasker.PERM_CONTACT_READ), eq(BRANCH))).willReturn(true);
        given(participantRepository.findByTenantIdAndMembershipId(TENANT, MEMBERSHIP))
                .willReturn(List.of(participant(1L, "Nguyen Van An")));

        List<ParticipantResponse> participants = service.listParticipants(MEMBERSHIP);

        assertThat(participants.get(0).getCustomerName()).isEqualTo("Nguyen Van An");
        assertThat(participants.get(0).getContactMasked()).isNull();
    }

    @Test
    @DisplayName("usage figures are withheld without usage-read permission")
    void usageFiguresWithheld() {
        given(entitlementRepository.findByTenantIdAndMembershipId(TENANT, MEMBERSHIP))
                .willReturn(List.of(entitlement(false)));

        EntitlementResponse response = service.listEntitlements(MEMBERSHIP).get(0);

        assertThat(response.getBalanceUnits()).isNull();
        assertThat(response.getAvailableUnits()).isNull();
        assertThat(response.getInitialUnits()).isNull();
        // The entitlement itself is still visible — its rules are not secret, its counts are.
        assertThat(response.getUsageKind()).isEqualTo("pt");
        assertThat(response.getUnitsPerUse()).isEqualTo(1);
        verify(usageLedgerRepository, never()).balanceForEntitlement(anyLong(), anyLong());
    }

    // ═══════════════════════════════════════════════════════════════════
    // Balance arithmetic
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("available = balance - reserved, and used comes from the ledger")
    void balanceArithmetic() {
        given(permissionEvaluator.hasPermission(any(),
                eq(MembershipPackageService.PERM_USAGE_READ), eq(BRANCH))).willReturn(true);
        given(entitlementRepository.findByTenantIdAndMembershipId(TENANT, MEMBERSHIP))
                .willReturn(List.of(entitlement(false)));
        given(usageLedgerRepository.balanceForEntitlement(TENANT, ENTITLEMENT)).willReturn(9);
        given(bookingRepository.reservedUnitsForEntitlement(TENANT, ENTITLEMENT)).willReturn(2);
        given(usageLedgerRepository.consumedForEntitlement(TENANT, ENTITLEMENT)).willReturn(3);

        EntitlementResponse response = service.listEntitlements(MEMBERSHIP).get(0);

        assertThat(response.getBalanceUnits()).isEqualTo(9);
        assertThat(response.getReservedUnits()).isEqualTo(2);
        assertThat(response.getAvailableUnits()).isEqualTo(7);
        assertThat(response.getUsedUnits()).isEqualTo(3);
        assertThat(response.getInitialUnits()).isEqualTo(12);
    }

    @Test
    @DisplayName("an unlimited entitlement reports no counts at all")
    void unlimitedHasNoCounts() {
        given(permissionEvaluator.hasPermission(any(),
                eq(MembershipPackageService.PERM_USAGE_READ), eq(BRANCH))).willReturn(true);
        given(entitlementRepository.findByTenantIdAndMembershipId(TENANT, MEMBERSHIP))
                .willReturn(List.of(entitlement(true)));

        EntitlementResponse response = service.listEntitlements(MEMBERSHIP).get(0);

        assertThat(response.getIsUnlimited()).isTrue();
        assertThat(response.getBalanceUnits()).isNull();
        assertThat(response.getAvailableUnits()).isNull();
        verify(usageLedgerRepository, never()).balanceForEntitlement(anyLong(), anyLong());
    }

    // ═══════════════════════════════════════════════════════════════════
    // Assigned trainer
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("an assigned trainer can read the package they are assigned to")
    void assignedTrainerCanRead() {
        given(permissionEvaluator.hasPermission(any(), eq("MEMBER_VIEW"), any())).willReturn(false);
        given(staffAssignmentRepository.existsCurrentAssignment(TENANT, MEMBERSHIP, 99L))
                .willReturn(true);
        given(entitlementRepository.findByTenantIdAndMembershipId(TENANT, MEMBERSHIP))
                .willReturn(List.of(entitlement(false)));
        given(usageLedgerRepository.balanceForEntitlement(TENANT, ENTITLEMENT)).willReturn(9);

        EntitlementResponse response = service.listEntitlements(MEMBERSHIP).get(0);

        // Assignment also lets them see the counts they need to run the session.
        assertThat(response.getBalanceUnits()).isEqualTo(9);
    }

    @Test
    @DisplayName("a trainer not assigned to this package cannot read it")
    void unassignedTrainerCannotRead() {
        given(permissionEvaluator.hasPermission(any(), eq("MEMBER_VIEW"), any())).willReturn(false);
        given(staffAssignmentRepository.existsCurrentAssignment(TENANT, MEMBERSHIP, 99L))
                .willReturn(false);

        assertThatThrownBy(() -> service.listEntitlements(MEMBERSHIP))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("usage history needs usage-read permission, not just package read")
    void usageHistoryNeedsItsOwnPermission() {
        assertThatThrownBy(() -> service.listUsageHistory(MEMBERSHIP, PageRequest.of(0, 20)))
                .isInstanceOf(InsufficientScopeException.class);
        verify(usageLedgerRepository, never()).findHistoryForMembership(anyLong(), anyLong(), any());
    }

    @Test
    @DisplayName("usage history is paginated, not returned whole")
    void usageHistoryIsPaginated() {
        given(permissionEvaluator.hasPermission(any(),
                eq(MembershipPackageService.PERM_USAGE_READ), eq(BRANCH))).willReturn(true);
        given(usageLedgerRepository.findHistoryForMembership(eq(TENANT), eq(MEMBERSHIP), any()))
                .willReturn(new PageImpl<>(List.of(
                        UsageLedger.builder().id(1L).tenant(tenant()).entitlement(entitlement(false))
                                .entryType("grant").deltaUnits(12).build()),
                        PageRequest.of(0, 20), 150));

        var page = service.listUsageHistory(MEMBERSHIP, PageRequest.of(0, 20));

        assertThat(page.getTotalElements()).isEqualTo(150);
        assertThat(page.getContent()).hasSize(1);
        assertThat(page.getContent().get(0).getEntryType()).isEqualTo("grant");
    }
}
