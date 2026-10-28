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
import vn.vfl.crm.dto.membership.GrantRequest;
import vn.vfl.crm.dto.membership.GrantResponse;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.membership.*;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.ServiceType;
import vn.vfl.crm.entity.product.PlanBenefit;
import vn.vfl.crm.entity.product.PlanBranchAccess;
import vn.vfl.crm.entity.product.Product;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.*;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.hoivien.MemberProvisioningService;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.*;

/**
 * BE-05: grant a membership package from a confirmed order item.
 *
 * <p>Covers the ticket's cases: unconfirmed order, order item from another tenant, payer
 * different from participant, customer that already has a member profile, quantity &gt; 1,
 * repeated idempotency key, and two concurrent requests.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MembershipGrantServiceTest {

    private static final Long TENANT = 1L;
    private static final Long BRANCH = 7L;
    private static final Long ORDER_ITEM = 500L;
    private static final Long PAYER = 900L;
    private static final Long USER_CUSTOMER = 901L;

    @Mock private MembershipRepository membershipRepository;
    @Mock private OrderItemRepository orderItemRepository;
    @Mock private MembershipParticipantRepository participantRepository;
    @Mock private MembershipEntitlementRepository entitlementRepository;
    @Mock private MembershipBranchAccessRepository branchAccessRepository;
    @Mock private UsageLedgerRepository usageLedgerRepository;
    @Mock private PlanBenefitRepository planBenefitRepository;
    @Mock private PlanBranchAccessRepository planBranchAccessRepository;
    @Mock private CustomerRepository customerRepository;
    @Mock private MemberProvisioningService memberProvisioningService;
    @Mock private PermissionEvaluator permissionEvaluator;
    @Mock private AuditService auditService;

    private MembershipGrantService service;

    @BeforeEach
    void setUp() {
        service = new MembershipGrantService(membershipRepository, orderItemRepository,
                participantRepository, entitlementRepository, branchAccessRepository,
                usageLedgerRepository, planBenefitRepository, planBranchAccessRepository,
                customerRepository, memberProvisioningService, permissionEvaluator,
                new MembershipDtoMapper(), auditService);

        TenantUserPrincipal principal = new TenantUserPrincipal(
                99L, "leader@vfl.vn", "x", true,
                List.of(new TenantUserPrincipal.TenantInfo(TENANT, "VFL", "VFL")),
                TENANT, "VFL", Set.of("LEADER"), Set.of(),
                Map.of(BRANCH, Set.of("LEADER")));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));

        // Default: permitted, nothing granted yet, no benefits, no plan branches.
        given(membershipRepository.findByTenantIdAndOrderItemIdOrderByInstanceNoAsc(anyLong(), anyLong()))
                .willReturn(List.of());
        given(planBenefitRepository.findByTenantIdAndProductVersionId(anyLong(), anyLong()))
                .willReturn(List.of());
        given(planBranchAccessRepository.findByTenantIdAndProductVersionId(anyLong(), anyLong()))
                .willReturn(List.of());
        given(membershipRepository.findMaxMembershipNoSuffix(TENANT)).willReturn(0L);
        given(membershipRepository.existsByTenantIdAndMembershipNo(anyLong(), anyString()))
                .willReturn(false);
        AtomicLong ids = new AtomicLong(1000);
        given(membershipRepository.save(any(Membership.class))).willAnswer(inv -> {
            Membership m = inv.getArgument(0);
            if (m.getId() == null) {
                m.setId(ids.incrementAndGet());
            }
            return m;
        });
        given(participantRepository.save(any(MembershipParticipant.class)))
                .willAnswer(inv -> inv.getArgument(0));
        given(entitlementRepository.save(any(MembershipEntitlement.class)))
                .willAnswer(inv -> {
                    MembershipEntitlement e = inv.getArgument(0);
                    if (e.getId() == null) {
                        e.setId(ids.incrementAndGet());
                    }
                    return e;
                });
        given(usageLedgerRepository.findByTenantIdAndIdempotencyKey(anyLong(), anyString()))
                .willReturn(Optional.empty());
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

    private Customer customer(Long id) {
        return Customer.builder().id(id).tenant(tenant())
                .customerCode("KH-" + id).fullName("Khach " + id).build();
    }

    private OrderItem orderItem(String orderStatus, String productType, int quantity) {
        Branch branch = new Branch();
        branch.setId(BRANCH);
        branch.setTenant(tenant());

        Order order = Order.builder().id(300L).tenant(tenant()).orderNo("HD-001")
                .branch(branch).customer(customer(PAYER)).status(orderStatus).build();

        Product product = Product.builder().id(20L).tenant(tenant())
                .code("MBS01").name("Goi Gym 12T").productType(productType)
                .revenueCategory("MBS").isActive(true).build();

        ProductVersion pv = ProductVersion.builder().id(40L).tenant(tenant()).product(product)
                .versionNo(1).durationMonths(12).durationDays(0)
                .maxParticipants(1).activationPaymentRatio(new BigDecimal("0.500000"))
                .cancelCutoffMinutes(120).deductLateCancel(true).deductNoShow(true)
                .maxFreezeCount(2).maxFreezeDays(60).build();

        return OrderItem.builder().id(ORDER_ITEM).tenant(tenant()).order(order).lineNo(1)
                .productVersion(pv).descriptionSnapshot("Goi Gym 12 Thang")
                .quantity(quantity).bonusSessions(0).bonusDays(0).bonusMonths(0).build();
    }

    private void permitted() {
        // requirePermission is void; leaving it unstubbed means "allowed".
    }

    private void denied() {
        willThrow(new InsufficientScopeException("MEMBER_MANAGE", BRANCH))
                .given(permissionEvaluator).requirePermission(any(), eq("MEMBER_MANAGE"), eq(BRANCH));
    }

    private GrantRequest request() {
        return GrantRequest.builder().orderItemId(ORDER_ITEM)
                .idempotencyKey("grant:500:abc-123").build();
    }

    // ═══════════════════════════════════════════════════════════════════
    // Preconditions
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("an order item from another tenant is not found — nothing is granted")
    void orderItemFromAnotherTenantIsNotFound() {
        given(orderItemRepository.findByTenantIdAndId(TENANT, ORDER_ITEM)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.grant(request()))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("OrderItem");
        verify(membershipRepository, never()).save(any());
    }

    @Test
    @DisplayName("a draft order cannot be granted")
    void draftOrderIsRejected() {
        given(orderItemRepository.findByTenantIdAndId(TENANT, ORDER_ITEM))
                .willReturn(Optional.of(orderItem("draft", "membership", 1)));
        permitted();

        assertThatThrownBy(() -> service.grant(request()))
                .isInstanceOf(StateConflictException.class)
                .extracting(e -> ((StateConflictException) e).getCode())
                .isEqualTo("ORDER_NOT_CONFIRMED");
        verify(membershipRepository, never()).save(any());
    }

    @Test
    @DisplayName("a cancelled order cannot be granted")
    void cancelledOrderIsRejected() {
        given(orderItemRepository.findByTenantIdAndId(TENANT, ORDER_ITEM))
                .willReturn(Optional.of(orderItem("cancelled", "membership", 1)));

        assertThatThrownBy(() -> service.grant(request()))
                .isInstanceOf(StateConflictException.class);
        verify(membershipRepository, never()).save(any());
    }

    @Test
    @DisplayName("a retail line is not granted as a package")
    void retailProductIsNotGrantable() {
        given(orderItemRepository.findByTenantIdAndId(TENANT, ORDER_ITEM))
                .willReturn(Optional.of(orderItem("confirmed", "retail", 1)));

        assertThatThrownBy(() -> service.grant(request()))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("PRODUCT_NOT_GRANTABLE");
        verify(membershipRepository, never()).save(any());
    }

    @Test
    @DisplayName("without the grant permission at the selling branch nothing is created")
    void deniedWithoutPermission() {
        given(orderItemRepository.findByTenantIdAndId(TENANT, ORDER_ITEM))
                .willReturn(Optional.of(orderItem("confirmed", "membership", 1)));
        denied();

        assertThatThrownBy(() -> service.grant(request()))
                .isInstanceOf(InsufficientScopeException.class);
        verify(membershipRepository, never()).save(any());
        verify(memberProvisioningService, never()).ensureMemberForCustomer(anyLong(), anyLong());
    }

    @Test
    @DisplayName("grant after confirmed payment does not require MEMBER_MANAGE again")
    void grantAfterPaymentUsesTheCallersPaymentAuthority() {
        given(orderItemRepository.findByTenantIdAndId(TENANT, ORDER_ITEM))
                .willReturn(Optional.of(orderItem("confirmed", "membership", 1)));
        given(customerRepository.findByTenantIdAndId(TENANT, PAYER))
                .willReturn(Optional.of(customer(PAYER)));
        denied();

        GrantResponse response = service.grantAfterPayment(request());

        assertThat(response.getMemberships()).hasSize(1);
        verify(permissionEvaluator, never())
                .requirePermission(any(), eq("MEMBER_MANAGE"), eq(BRANCH));
    }

    // ═══════════════════════════════════════════════════════════════════
    // Happy path
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("grant creates the package, participant, branch access and member profile")
    void grantCreatesTheWholeAggregate() {
        given(orderItemRepository.findByTenantIdAndId(TENANT, ORDER_ITEM))
                .willReturn(Optional.of(orderItem("confirmed", "membership", 1)));
        given(customerRepository.findByTenantIdAndId(TENANT, PAYER))
                .willReturn(Optional.of(customer(PAYER)));

        GrantResponse response = service.grant(request());

        assertThat(response.getInstanceCount()).isEqualTo(1);
        assertThat(response.isIdempotentReplay()).isFalse();
        assertThat(response.getMemberships()).hasSize(1);
        assertThat(response.getMemberships().get(0).getStatus()).isEqualTo("pending");

        // Policy snapshots are frozen at grant time.
        ArgumentCaptor<Membership> saved = ArgumentCaptor.forClass(Membership.class);
        verify(membershipRepository).save(saved.capture());
        assertThat(saved.getValue().getMaxFreezeCountSnapshot()).isEqualTo(2);
        assertThat(saved.getValue().getActivationPaymentRatioSnapshot())
                .isEqualByComparingTo("0.500000");
        assertThat(saved.getValue().getInstanceNo()).isEqualTo(1);

        verify(participantRepository).save(any(MembershipParticipant.class));
        // No plan branch rows: falls back to the selling branch so the package is usable.
        ArgumentCaptor<MembershipBranchAccess> access =
                ArgumentCaptor.forClass(MembershipBranchAccess.class);
        verify(branchAccessRepository).save(access.capture());
        assertThat(access.getValue().getBranch().getId()).isEqualTo(BRANCH);

        // The member profile is provisioned through the sanctioned path, reusing the customer.
        verify(memberProvisioningService).ensureMemberForCustomer(PAYER, BRANCH);
        verify(customerRepository, never()).save(any());
    }

    @Test
    @DisplayName("membership number is derived from existing numbering, not from the clock")
    void membershipNumberIsNotClockBased() {
        given(orderItemRepository.findByTenantIdAndId(TENANT, ORDER_ITEM))
                .willReturn(Optional.of(orderItem("confirmed", "membership", 1)));
        given(customerRepository.findByTenantIdAndId(TENANT, PAYER))
                .willReturn(Optional.of(customer(PAYER)));
        given(membershipRepository.findMaxMembershipNoSuffix(TENANT)).willReturn(1041L);

        service.grant(request());

        ArgumentCaptor<Membership> saved = ArgumentCaptor.forClass(Membership.class);
        verify(membershipRepository).save(saved.capture());
        assertThat(saved.getValue().getMembershipNo()).isEqualTo("MEM-001042");
    }

    @Test
    @DisplayName("the payer and the user of the package can be different people")
    void payerDiffersFromParticipant() {
        given(orderItemRepository.findByTenantIdAndId(TENANT, ORDER_ITEM))
                .willReturn(Optional.of(orderItem("confirmed", "membership", 1)));
        given(customerRepository.findByTenantIdAndId(TENANT, USER_CUSTOMER))
                .willReturn(Optional.of(customer(USER_CUSTOMER)));

        GrantRequest req = request();
        req.setParticipants(List.of(GrantRequest.Participant.builder()
                .customerId(USER_CUSTOMER).relationshipLabel("Con").build()));

        service.grant(req);

        ArgumentCaptor<MembershipParticipant> participant =
                ArgumentCaptor.forClass(MembershipParticipant.class);
        verify(participantRepository).save(participant.capture());
        assertThat(participant.getValue().getCustomer().getId())
                .as("the participant is the user, not the payer")
                .isEqualTo(USER_CUSTOMER);
        assertThat(participant.getValue().getRelationshipLabel()).isEqualTo("Con");
        // The profile is created for the user, not for the payer.
        verify(memberProvisioningService).ensureMemberForCustomer(USER_CUSTOMER, BRANCH);
        verify(memberProvisioningService, never()).ensureMemberForCustomer(PAYER, BRANCH);
    }

    @Test
    @DisplayName("a customer who already has a member profile is reused, not duplicated")
    void existingMemberIsReused() {
        given(orderItemRepository.findByTenantIdAndId(TENANT, ORDER_ITEM))
                .willReturn(Optional.of(orderItem("confirmed", "membership", 1)));
        given(customerRepository.findByTenantIdAndId(TENANT, PAYER))
                .willReturn(Optional.of(customer(PAYER)));

        service.grant(request());

        // Reuse is MemberProvisioningService's contract; the grant must go through it exactly
        // once and must never touch member CRUD or write a member status itself.
        verify(memberProvisioningService, times(1)).ensureMemberForCustomer(PAYER, BRANCH);
    }

    @Test
    @DisplayName("a participant customer from another tenant is not found")
    void participantFromAnotherTenantIsRejected() {
        given(orderItemRepository.findByTenantIdAndId(TENANT, ORDER_ITEM))
                .willReturn(Optional.of(orderItem("confirmed", "membership", 1)));
        given(customerRepository.findByTenantIdAndId(TENANT, 4242L)).willReturn(Optional.empty());

        GrantRequest req = request();
        req.setParticipants(List.of(
                GrantRequest.Participant.builder().customerId(4242L).build()));

        assertThatThrownBy(() -> service.grant(req))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Customer");
        verify(membershipRepository, never()).save(any());
    }

    // ═══════════════════════════════════════════════════════════════════
    // Quantity and instances
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("quantity 3 creates three instances numbered 1..3, not one")
    void quantityCreatesEveryInstance() {
        given(orderItemRepository.findByTenantIdAndId(TENANT, ORDER_ITEM))
                .willReturn(Optional.of(orderItem("confirmed", "membership", 3)));
        given(customerRepository.findByTenantIdAndId(TENANT, PAYER))
                .willReturn(Optional.of(customer(PAYER)));

        GrantResponse response = service.grant(request());

        assertThat(response.getInstanceCount()).isEqualTo(3);
        assertThat(response.getMemberships()).hasSize(3);

        ArgumentCaptor<Membership> saved = ArgumentCaptor.forClass(Membership.class);
        verify(membershipRepository, times(3)).save(saved.capture());
        assertThat(saved.getAllValues()).extracting(Membership::getInstanceNo)
                .containsExactly(1, 2, 3);
        // Distinct membership numbers, one participant row per instance.
        assertThat(saved.getAllValues()).extracting(Membership::getMembershipNo)
                .doesNotHaveDuplicates();
        verify(participantRepository, times(3)).save(any());
    }

    @Test
    @DisplayName("quantity 2 with two named users assigns one user per instance")
    void participantPerInstance() {
        given(orderItemRepository.findByTenantIdAndId(TENANT, ORDER_ITEM))
                .willReturn(Optional.of(orderItem("confirmed", "membership", 2)));
        given(customerRepository.findByTenantIdAndId(TENANT, PAYER))
                .willReturn(Optional.of(customer(PAYER)));
        given(customerRepository.findByTenantIdAndId(TENANT, USER_CUSTOMER))
                .willReturn(Optional.of(customer(USER_CUSTOMER)));

        GrantRequest req = request();
        req.setParticipants(List.of(
                GrantRequest.Participant.builder().customerId(PAYER).build(),
                GrantRequest.Participant.builder().customerId(USER_CUSTOMER).build()));

        service.grant(req);

        ArgumentCaptor<MembershipParticipant> participants =
                ArgumentCaptor.forClass(MembershipParticipant.class);
        verify(participantRepository, times(2)).save(participants.capture());
        assertThat(participants.getAllValues()).extracting(p -> p.getCustomer().getId())
                .containsExactly(PAYER, USER_CUSTOMER);
    }

    @Test
    @DisplayName("a participant count that matches neither 1 nor the quantity is a field error")
    void mismatchedParticipantCountIsRejected() {
        given(orderItemRepository.findByTenantIdAndId(TENANT, ORDER_ITEM))
                .willReturn(Optional.of(orderItem("confirmed", "membership", 3)));
        given(customerRepository.findByTenantIdAndId(anyLong(), anyLong()))
                .willReturn(Optional.of(customer(PAYER)));

        GrantRequest req = request();
        req.setParticipants(List.of(
                GrantRequest.Participant.builder().customerId(PAYER).build(),
                GrantRequest.Participant.builder().customerId(USER_CUSTOMER).build()));

        assertThatThrownBy(() -> service.grant(req))
                .isInstanceOf(FieldValidationException.class);
        verify(membershipRepository, never()).save(any());
    }

    @Test
    @DisplayName("a non-positive quantity is a state conflict, not a silent single grant")
    void invalidQuantityIsRejected() {
        given(orderItemRepository.findByTenantIdAndId(TENANT, ORDER_ITEM))
                .willReturn(Optional.of(orderItem("confirmed", "membership", 0)));

        assertThatThrownBy(() -> service.grant(request()))
                .isInstanceOf(StateConflictException.class);
        verify(membershipRepository, never()).save(any());
    }

    // ═══════════════════════════════════════════════════════════════════
    // Policy P03
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("a bearer ticket is refused while P03 is open — no fake member is created")
    void bearerIsRefusedUnderP03() {
        given(orderItemRepository.findByTenantIdAndId(TENANT, ORDER_ITEM))
                .willReturn(Optional.of(orderItem("confirmed", "day_pass", 1)));

        GrantRequest req = request();
        req.setParticipants(List.of(
                GrantRequest.Participant.builder().isBearer(true).build()));

        assertThatThrownBy(() -> service.grant(req))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("POLICY_NOT_CONFIGURED");
        verify(membershipRepository, never()).save(any());
        verify(memberProvisioningService, never()).ensureMemberForCustomer(anyLong(), anyLong());
    }

    @Test
    @DisplayName("a multi-person plan with no quota policy is refused, not guessed at")
    void familyPlanWithoutQuotaPolicyIsRefused() {
        // What D13 leaves open is not "may we sell Family" but "is the session quota shared or
        // per person". Without an answer the entitlements cannot be computed, and guessing from
        // the participant count is exactly how the wrong benefits get granted.
        OrderItem item = orderItem("confirmed", "membership", 1);
        item.getProductVersion().setMaxParticipants(4);
        item.getProductVersion().setQuotaPolicy(null);
        given(orderItemRepository.findByTenantIdAndId(TENANT, ORDER_ITEM)).willReturn(Optional.of(item));

        assertThatThrownBy(() -> service.grant(request()))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("POLICY_NOT_CONFIGURED");
        verify(membershipRepository, never()).save(any());
    }

    @Test
    @DisplayName("a multi-person plan WITH a quota policy grants one package holding everyone")
    void familyPlanWithQuotaPolicyGrantsOnePackage() {
        // §5.1: one contract, one Family package, several participants — not one package per
        // person and not one contract per person.
        OrderItem item = orderItem("confirmed", "membership", 1);
        item.getProductVersion().setMaxParticipants(4);
        item.getProductVersion().setQuotaPolicy("shared");
        given(orderItemRepository.findByTenantIdAndId(TENANT, ORDER_ITEM)).willReturn(Optional.of(item));
        given(customerRepository.findByTenantIdAndId(eq(TENANT), anyLong()))
                .willAnswer(inv -> Optional.of(customer(inv.getArgument(1))));

        GrantRequest req = request();
        req.setParticipants(List.of(
                GrantRequest.Participant.builder().customerId(PAYER).build(),
                GrantRequest.Participant.builder().customerId(PAYER + 1).build(),
                GrantRequest.Participant.builder().customerId(PAYER + 2).build()));

        GrantResponse res = service.grant(req);

        assertThat(res.getInstanceCount()).as("một gói, không phải ba").isEqualTo(1);
        // Ba chỗ ngồi trên cùng một gói.
        verify(participantRepository, times(3)).save(any());
    }

    @Test
    @DisplayName("the same person cannot take two seats on one Family package")
    void familyRefusesDuplicateParticipant() {
        OrderItem item = orderItem("confirmed", "membership", 1);
        item.getProductVersion().setMaxParticipants(4);
        item.getProductVersion().setQuotaPolicy("shared");
        given(orderItemRepository.findByTenantIdAndId(TENANT, ORDER_ITEM)).willReturn(Optional.of(item));

        GrantRequest req = request();
        req.setParticipants(List.of(
                GrantRequest.Participant.builder().customerId(PAYER).build(),
                GrantRequest.Participant.builder().customerId(PAYER).build()));

        // Hai ghế cho một người: quyền lợi đếm hai lần, và chuyển nhượng không biết chuyển ghế nào.
        assertThatThrownBy(() -> service.grant(req))
                .isInstanceOf(FieldValidationException.class);
        verify(membershipRepository, never()).save(any());
    }

    @Test
    @DisplayName("more participants than the plan allows is refused")
    void familyRefusesMoreThanMaxParticipants() {
        OrderItem item = orderItem("confirmed", "membership", 1);
        item.getProductVersion().setMaxParticipants(2);
        item.getProductVersion().setQuotaPolicy("per_person");
        given(orderItemRepository.findByTenantIdAndId(TENANT, ORDER_ITEM)).willReturn(Optional.of(item));

        GrantRequest req = request();
        req.setParticipants(List.of(
                GrantRequest.Participant.builder().customerId(PAYER).build(),
                GrantRequest.Participant.builder().customerId(PAYER + 1).build(),
                GrantRequest.Participant.builder().customerId(PAYER + 2).build()));

        assertThatThrownBy(() -> service.grant(req))
                .isInstanceOf(FieldValidationException.class);
        verify(membershipRepository, never()).save(any());
    }

    // ═══════════════════════════════════════════════════════════════════
    // Idempotency and concurrency
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("a retry returns the earlier result and creates nothing")
    void retryReturnsTheEarlierResult() {
        OrderItem item = orderItem("confirmed", "membership", 1);
        given(orderItemRepository.findByTenantIdAndId(TENANT, ORDER_ITEM)).willReturn(Optional.of(item));
        given(customerRepository.findByTenantIdAndId(TENANT, PAYER))
                .willReturn(Optional.of(customer(PAYER)));

        Membership already = Membership.builder().id(1001L).tenant(tenant()).orderItem(item)
                .membershipNo("MEM-000042").instanceNo(1).status("pending")
                .maxParticipantsSnapshot(1).activationPaymentRatioSnapshot(new BigDecimal("0.5"))
                .build();
        given(membershipRepository.findByTenantIdAndOrderItemIdOrderByInstanceNoAsc(TENANT, ORDER_ITEM))
                .willReturn(List.of(already));
        given(participantRepository.findByTenantIdAndMembershipId(TENANT, 1001L))
                .willReturn(List.of(MembershipParticipant.builder()
                        .id(1L).customer(customer(PAYER)).build()));

        GrantResponse response = service.grant(request());

        assertThat(response.isIdempotentReplay()).isTrue();
        assertThat(response.getMemberships()).hasSize(1);
        assertThat(response.getMemberships().get(0).getMembershipNo()).isEqualTo("MEM-000042");

        /* KHÔNG bảng nào được ghi thêm — cả năm.
        
           Bản cũ chỉ kiểm `memberships` và `usage_ledger`. Đó là chỗ tiêu chí nghiệm thu §20
           dòng 8 chỉ ra: một lượt replay ghi thêm một participant hoặc một entitlement thì
           gói sẽ có hai người sử dụng, hoặc quyền lợi gấp đôi — và không ca nào bắt được.
           Danh sách này là TOÀN BỘ các bảng mà `createInstance` ghi vào. */
        verify(membershipRepository, never()).save(any());
        verify(usageLedgerRepository, never()).save(any());
        verify(participantRepository, never()).save(any());
        verify(entitlementRepository, never()).save(any());
        verify(branchAccessRepository, never()).save(any());
        // Hồ sơ hội viên cũng không được dựng lại: nó là một output của lượt cấp đầu tiên.
        verify(memberProvisioningService, never()).ensureMemberForCustomer(anyLong(), anyLong());
    }

    @Test
    @DisplayName("the same order item re-granted for a different user is a 409, not a silent success")
    void replayWithDifferentParticipantIsConflict() {
        OrderItem item = orderItem("confirmed", "membership", 1);
        given(orderItemRepository.findByTenantIdAndId(TENANT, ORDER_ITEM)).willReturn(Optional.of(item));
        given(customerRepository.findByTenantIdAndId(TENANT, USER_CUSTOMER))
                .willReturn(Optional.of(customer(USER_CUSTOMER)));

        Membership already = Membership.builder().id(1001L).tenant(tenant()).orderItem(item)
                .membershipNo("MEM-000042").instanceNo(1).status("pending").build();
        given(membershipRepository.findByTenantIdAndOrderItemIdOrderByInstanceNoAsc(TENANT, ORDER_ITEM))
                .willReturn(List.of(already));
        // Previously granted to the payer.
        given(participantRepository.findByTenantIdAndMembershipId(TENANT, 1001L))
                .willReturn(List.of(MembershipParticipant.builder()
                        .id(1L).customer(customer(PAYER)).build()));

        GrantRequest req = request();
        req.setParticipants(List.of(
                GrantRequest.Participant.builder().customerId(USER_CUSTOMER).build()));

        assertThatThrownBy(() -> service.grant(req))
                .isInstanceOf(IdempotencyConflictException.class);
        verify(membershipRepository, never()).save(any());
    }

    @Test
    @DisplayName("a replay that would change the instance count is a 409")
    void replayWithDifferentQuantityIsConflict() {
        OrderItem item = orderItem("confirmed", "membership", 3);
        given(orderItemRepository.findByTenantIdAndId(TENANT, ORDER_ITEM)).willReturn(Optional.of(item));
        given(customerRepository.findByTenantIdAndId(TENANT, PAYER))
                .willReturn(Optional.of(customer(PAYER)));
        given(membershipRepository.findByTenantIdAndOrderItemIdOrderByInstanceNoAsc(TENANT, ORDER_ITEM))
                .willReturn(List.of(Membership.builder().id(1001L).tenant(tenant())
                        .orderItem(item).instanceNo(1).status("pending").build()));

        assertThatThrownBy(() -> service.grant(request()))
                .isInstanceOf(IdempotencyConflictException.class);
        verify(membershipRepository, never()).save(any());
    }

    @Test
    @DisplayName("the order-item lock is taken before the decisive existence read")
    void lockPrecedesTheExistenceCheck() {
        given(orderItemRepository.findByTenantIdAndId(TENANT, ORDER_ITEM))
                .willReturn(Optional.of(orderItem("confirmed", "membership", 1)));
        given(customerRepository.findByTenantIdAndId(TENANT, PAYER))
                .willReturn(Optional.of(customer(PAYER)));

        service.grant(request());

        // Without this ordering two concurrent grants both see "nothing granted" and both
        // insert, colliding on (tenant_id, order_item_id, instance_no).
        InOrderHelper.assertLockThenRead(membershipRepository);
    }

    /** Keeps the ordering assertion readable in the test above. */
    static final class InOrderHelper {
        static void assertLockThenRead(MembershipRepository repo) {
            var order = inOrder(repo);
            order.verify(repo).lockOrderItemGrant(anyInt(), eq(ORDER_ITEM));
            order.verify(repo).findByTenantIdAndOrderItemIdOrderByInstanceNoAsc(TENANT, ORDER_ITEM);
        }
    }

    // ═══════════════════════════════════════════════════════════════════
    // Entitlements and ledger
    // ═══════════════════════════════════════════════════════════════════

    private PlanBenefit benefit(String usageKind, String allocationScope, Integer totalUnits) {
        ServiceType serviceType = new ServiceType();
        serviceType.setId(60L);
        return PlanBenefit.builder().id(70L).tenant(tenant())
                .serviceType(serviceType).usageKind(usageKind)
                .allocationScope(allocationScope).totalUnits(totalUnits)
                .unitsPerUse(1).build();
    }

    @Test
    @DisplayName("a metered benefit becomes an entitlement plus one opening grant ledger entry")
    void meteredBenefitOpensLedger() {
        given(orderItemRepository.findByTenantIdAndId(TENANT, ORDER_ITEM))
                .willReturn(Optional.of(orderItem("confirmed", "pt_package", 1)));
        given(customerRepository.findByTenantIdAndId(TENANT, PAYER))
                .willReturn(Optional.of(customer(PAYER)));
        given(planBenefitRepository.findByTenantIdAndProductVersionId(anyLong(), anyLong()))
                .willReturn(List.of(benefit("pt", "per_person", 12)));

        service.grant(request());

        ArgumentCaptor<MembershipEntitlement> entitlement =
                ArgumentCaptor.forClass(MembershipEntitlement.class);
        verify(entitlementRepository).save(entitlement.capture());
        assertThat(entitlement.getValue().getInitialUnitsSnapshot()).isEqualTo(12);
        assertThat(entitlement.getValue().getIsUnlimited()).isFalse();
        assertThat(entitlement.getValue().getParticipant())
                .as("per_person binds the entitlement to the participant").isNotNull();

        ArgumentCaptor<UsageLedger> ledger = ArgumentCaptor.forClass(UsageLedger.class);
        verify(usageLedgerRepository).save(ledger.capture());
        assertThat(ledger.getValue().getEntryType()).isEqualTo("grant");
        assertThat(ledger.getValue().getDeltaUnits()).isEqualTo(12);
        assertThat(ledger.getValue().getIdempotencyKey())
                .as("deterministic, so a replay writes nothing new")
                .isEqualTo("grant:500:1:grant:" + entitlement.getValue().getId());
    }

    @Test
    @DisplayName("an unlimited benefit gets an entitlement but no ledger entry")
    void unlimitedBenefitHasNoOpeningEntry() {
        given(orderItemRepository.findByTenantIdAndId(TENANT, ORDER_ITEM))
                .willReturn(Optional.of(orderItem("confirmed", "membership", 1)));
        given(customerRepository.findByTenantIdAndId(TENANT, PAYER))
                .willReturn(Optional.of(customer(PAYER)));
        given(planBenefitRepository.findByTenantIdAndProductVersionId(anyLong(), anyLong()))
                .willReturn(List.of(benefit("access", "shared", null)));

        service.grant(request());

        ArgumentCaptor<MembershipEntitlement> entitlement =
                ArgumentCaptor.forClass(MembershipEntitlement.class);
        verify(entitlementRepository).save(entitlement.capture());
        assertThat(entitlement.getValue().getIsUnlimited()).isTrue();
        assertThat(entitlement.getValue().getParticipant())
                .as("shared entitlements span the package").isNull();

        // ck_usage_ledger_4 requires delta_units > 0 for a 'grant' entry; there are no units.
        verify(usageLedgerRepository, never()).save(any());
    }

    @Test
    @DisplayName("branch access is snapshotted from the plan, not from the selling branch")
    void branchAccessSnapshotComesFromThePlan() {
        given(orderItemRepository.findByTenantIdAndId(TENANT, ORDER_ITEM))
                .willReturn(Optional.of(orderItem("confirmed", "membership", 1)));
        given(customerRepository.findByTenantIdAndId(TENANT, PAYER))
                .willReturn(Optional.of(customer(PAYER)));

        Branch b1 = new Branch();
        b1.setId(11L);
        Branch b2 = new Branch();
        b2.setId(12L);
        given(planBranchAccessRepository.findByTenantIdAndProductVersionId(anyLong(), anyLong()))
                .willReturn(List.of(
                        PlanBranchAccess.builder().id(1L).tenant(tenant()).branch(b1).build(),
                        PlanBranchAccess.builder().id(2L).tenant(tenant()).branch(b2).build()));

        service.grant(request());

        ArgumentCaptor<MembershipBranchAccess> access =
                ArgumentCaptor.forClass(MembershipBranchAccess.class);
        verify(branchAccessRepository, times(2)).save(access.capture());
        assertThat(access.getAllValues()).extracting(a -> a.getBranch().getId())
                .containsExactly(11L, 12L);
    }

    @Test
    @DisplayName("bonus sessions on the line become a separate bonus entry, not a bigger grant")
    void bonusSessionsAreASeparateEntry() {
        OrderItem item = orderItem("confirmed", "pt_package", 1);
        item.setBonusSessions(2);
        given(orderItemRepository.findByTenantIdAndId(TENANT, ORDER_ITEM)).willReturn(Optional.of(item));
        given(customerRepository.findByTenantIdAndId(TENANT, PAYER))
                .willReturn(Optional.of(customer(PAYER)));
        given(planBenefitRepository.findByTenantIdAndProductVersionId(anyLong(), anyLong()))
                .willReturn(List.of(benefit("pt", "per_person", 12)));

        service.grant(request());

        ArgumentCaptor<UsageLedger> ledger = ArgumentCaptor.forClass(UsageLedger.class);
        verify(usageLedgerRepository, times(2)).save(ledger.capture());
        assertThat(ledger.getAllValues()).extracting(UsageLedger::getEntryType)
                .containsExactly("grant", "bonus");
        assertThat(ledger.getAllValues()).extracting(UsageLedger::getDeltaUnits)
                .containsExactly(12, 2);
    }

    @Test
    @DisplayName("an already-written ledger key is not written twice")
    void ledgerEntryIsNotDuplicated() {
        given(orderItemRepository.findByTenantIdAndId(TENANT, ORDER_ITEM))
                .willReturn(Optional.of(orderItem("confirmed", "pt_package", 1)));
        given(customerRepository.findByTenantIdAndId(TENANT, PAYER))
                .willReturn(Optional.of(customer(PAYER)));
        given(planBenefitRepository.findByTenantIdAndProductVersionId(anyLong(), anyLong()))
                .willReturn(List.of(benefit("pt", "per_person", 12)));
        given(usageLedgerRepository.findByTenantIdAndIdempotencyKey(anyLong(), anyString()))
                .willReturn(Optional.of(UsageLedger.builder().id(5L).build()));

        service.grant(request());

        verify(usageLedgerRepository, never()).save(any());
    }
}
