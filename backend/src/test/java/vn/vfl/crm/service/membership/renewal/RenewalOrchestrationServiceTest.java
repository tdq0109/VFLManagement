package vn.vfl.crm.service.membership.renewal;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.membership.RenewalRequest;
import vn.vfl.crm.dto.membership.RenewalResponse;
import vn.vfl.crm.dto.sales.CreateOrderRequest;
import vn.vfl.crm.dto.sales.OrderResponse;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.customer.Lead;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.*;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.sales.OrderService;

import java.time.OffsetDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

/**
 * BE-10D: starting a renewal.
 *
 * <p>The rules under test: a renewal is a new sale, not an extension; it never confirms money;
 * and submitting twice does not raise two orders.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RenewalOrchestrationServiceTest {

    private static final Long TENANT = 1L;
    private static final Long BRANCH = 7L;
    private static final Long SOURCE = 1001L;
    private static final Long CUSTOMER = 900L;
    private static final Long TARGET_VERSION = 41L;
    private static final Long LEAD = 600L;
    private static final Long ORDER = 700L;

    @Mock private MembershipRepository membershipRepository;
    @Mock private ProductVersionRepository productVersionRepository;
    @Mock private LeadRepository leadRepository;
    @Mock private OrderService orderService;
    @Mock private OrderRepository orderRepository;
    @Mock private RenewalPolicyProvider renewalPolicyProvider;
    @Mock private PermissionEvaluator permissionEvaluator;
    @Mock private AuditService auditService;

    private RenewalOrchestrationService service;

    @BeforeEach
    void setUp() {
        service = new RenewalOrchestrationService(membershipRepository, productVersionRepository,
                leadRepository, orderService, orderRepository, renewalPolicyProvider,
                permissionEvaluator, auditService);

        TenantUserPrincipal principal = new TenantUserPrincipal(77L, "sale@vfl.vn", "x", true,
                List.of(new TenantUserPrincipal.TenantInfo(TENANT, "VFL", "VFL")),
                TENANT, "VFL", Set.of("STAFF"), Set.of(), Map.of(BRANCH, Set.of("STAFF")));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));

        given(membershipRepository.findByTenantIdAndId(TENANT, SOURCE))
                .willReturn(Optional.of(sourceMembership("active", OffsetDateTime.now().plusDays(20))));
        given(productVersionRepository.findById(TARGET_VERSION)).willReturn(Optional.of(
                ProductVersion.builder().id(TARGET_VERSION).tenant(tenant()).durationMonths(12).build()));
        given(leadRepository.findOpenRenewalForMembership(anyLong(), anyLong(), any()))
                .willReturn(Optional.empty());
        given(leadRepository.save(any(Lead.class))).willAnswer(i -> {
            Lead l = i.getArgument(0);
            if (l.getId() == null) {
                l.setId(LEAD);
            }
            return l;
        });
        given(orderRepository.findFirstByTenantIdAndLeadIdAndStatus(anyLong(), anyLong(), anyString()))
                .willReturn(Optional.empty());
        OrderResponse created = new OrderResponse();
        created.setId(ORDER);
        given(orderService.createOrder(any())).willReturn(created);
        given(orderRepository.findByTenantIdAndId(TENANT, ORDER)).willReturn(Optional.of(
                Order.builder().id(ORDER).tenant(tenant()).status("draft").build()));
        policy(RenewalPolicy.StartRule.AFTER_SOURCE_ENDS, false, null);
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

    private Membership sourceMembership(String status, OffsetDateTime validUntil) {
        Branch branch = new Branch();
        branch.setId(BRANCH);
        Order order = Order.builder().id(300L).tenant(tenant()).branch(branch)
                .customer(Customer.builder().id(CUSTOMER).fullName("Khach").build())
                .status("confirmed").build();
        OrderItem item = OrderItem.builder().id(500L).tenant(tenant()).order(order).build();
        return Membership.builder().id(SOURCE).tenant(tenant()).orderItem(item)
                .membershipNo("MEM-001042").status(status).validUntil(validUntil).build();
    }

    private void policy(RenewalPolicy.StartRule rule, boolean allowOverlap, Integer windowDays) {
        given(renewalPolicyProvider.forTenant(TENANT))
                .willReturn(Optional.of(new RenewalPolicy(rule, allowOverlap, windowDays)));
    }

    private RenewalRequest request() {
        return RenewalRequest.builder().productVersionId(TARGET_VERSION).quantity(1).build();
    }

    // ═══════════════════════════════════════════════════════════════════
    // Policy gate
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("renewal is refused while the policy is unconfigured")
    void unconfiguredPolicyRefuses() {
        given(renewalPolicyProvider.forTenant(TENANT)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.initiateRenewal(SOURCE, request()))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("POLICY_NOT_CONFIGURED");
        verify(orderService, never()).createOrder(any());
        verify(leadRepository, never()).save(any());
    }

    // ═══════════════════════════════════════════════════════════════════
    // Renewal is a sale, not an extension
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("renewal creates an opportunity and a draft order, and grants nothing")
    void createsOpportunityAndDraftOrder() {
        RenewalResponse response = service.initiateRenewal(SOURCE, request());

        ArgumentCaptor<Lead> lead = ArgumentCaptor.forClass(Lead.class);
        verify(leadRepository).save(lead.capture());
        assertThat(lead.getValue().getOpportunityType()).isEqualTo("renewal");
        // ck_v2_lead_source requires the source link for any non-new_sale opportunity.
        assertThat(lead.getValue().getSourceMembership().getId()).isEqualTo(SOURCE);

        ArgumentCaptor<CreateOrderRequest> order = ArgumentCaptor.forClass(CreateOrderRequest.class);
        verify(orderService).createOrder(order.capture());
        assertThat(order.getValue().getCustomerId()).isEqualTo(CUSTOMER);
        assertThat(order.getValue().getLeadId()).isEqualTo(LEAD);
        assertThat(order.getValue().getItems()).hasSize(1);

        assertThat(response.getOrderStatus()).isEqualTo("draft");
        assertThat(response.getSourceMembershipNo()).isEqualTo("MEM-001042");
    }

    @Test
    @DisplayName("renewal never extends the source package")
    void doesNotExtendTheSource() {
        Membership source = sourceMembership("active", OffsetDateTime.now().plusDays(20));
        OffsetDateTime originalValidUntil = source.getValidUntil();
        given(membershipRepository.findByTenantIdAndId(TENANT, SOURCE)).willReturn(Optional.of(source));

        service.initiateRenewal(SOURCE, request());

        // Billing once and delivering twice is exactly what this must not do.
        assertThat(source.getValidUntil()).isEqualTo(originalValidUntil);
        verify(membershipRepository, never()).save(any());
    }

    @Test
    @DisplayName("renewal confirms no money — the order stays a draft")
    void doesNotConfirmMoney() {
        service.initiateRenewal(SOURCE, request());

        verify(orderService).createOrder(any());
        verify(orderService, never()).confirmOrder(anyLong());
    }

    @Test
    @DisplayName("the response points at the grant step rather than pretending to have granted")
    void tellsTheCallerWhatIsNext() {
        RenewalResponse response = service.initiateRenewal(SOURCE, request());

        assertThat(response.getNextStep()).contains("grant");
        assertThat(response.getOrderId()).isEqualTo("700");
    }

    // ═══════════════════════════════════════════════════════════════════
    // Duplicate prevention
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("an open renewal opportunity is reused, not duplicated")
    void reusesOpenOpportunity() {
        Lead existing = Lead.builder().id(LEAD).tenant(tenant()).stage("contacted")
                .opportunityType("renewal").build();
        given(leadRepository.findOpenRenewalForMembership(eq(TENANT), eq(SOURCE), any()))
                .willReturn(Optional.of(existing));

        service.initiateRenewal(SOURCE, request());

        verify(leadRepository, never()).save(any());
        verify(orderService).createOrder(any());
    }

    @Test
    @DisplayName("an existing draft order is returned instead of a second one being raised")
    void reusesExistingDraftOrder() {
        Lead existing = Lead.builder().id(LEAD).tenant(tenant()).stage("new")
                .opportunityType("renewal").build();
        given(leadRepository.findOpenRenewalForMembership(eq(TENANT), eq(SOURCE), any()))
                .willReturn(Optional.of(existing));
        given(orderRepository.findFirstByTenantIdAndLeadIdAndStatus(TENANT, LEAD, "draft"))
                .willReturn(Optional.of(Order.builder().id(ORDER).tenant(tenant())
                        .status("draft").build()));

        RenewalResponse response = service.initiateRenewal(SOURCE, request());

        assertThat(response.isReusedExistingDraft()).isTrue();
        verify(orderService, never()).createOrder(any());
    }

    @Test
    @DisplayName("the source package is locked before the duplicate check")
    void lockPrecedesDuplicateCheck() {
        service.initiateRenewal(SOURCE, request());

        var order = inOrder(membershipRepository, leadRepository);
        order.verify(membershipRepository).lockOrderItemGrant(anyInt(), eq(SOURCE));
        order.verify(leadRepository).findOpenRenewalForMembership(eq(TENANT), eq(SOURCE), any());
    }

    // ═══════════════════════════════════════════════════════════════════
    // Validation
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("a source package from another tenant is not found")
    void sourceFromAnotherTenantNotFound() {
        given(membershipRepository.findByTenantIdAndId(TENANT, SOURCE)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.initiateRenewal(SOURCE, request()))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(orderService, never()).createOrder(any());
    }

    @Test
    @DisplayName("a target product version from another tenant is a field error")
    void targetFromAnotherTenantRejected() {
        Tenant other = new Tenant();
        other.setId(2L);
        given(productVersionRepository.findById(TARGET_VERSION)).willReturn(Optional.of(
                ProductVersion.builder().id(TARGET_VERSION).tenant(other).build()));

        assertThatThrownBy(() -> service.initiateRenewal(SOURCE, request()))
                .isInstanceOf(FieldValidationException.class);
        verify(orderService, never()).createOrder(any());
    }

    @Test
    @DisplayName("a cancelled package cannot be renewed")
    void cancelledSourceRefused() {
        given(membershipRepository.findByTenantIdAndId(TENANT, SOURCE))
                .willReturn(Optional.of(sourceMembership("cancelled", OffsetDateTime.now().plusDays(20))));

        assertThatThrownBy(() -> service.initiateRenewal(SOURCE, request()))
                .isInstanceOf(StateConflictException.class)
                .extracting(e -> ((StateConflictException) e).getCode())
                .isEqualTo("SOURCE_NOT_RENEWABLE");
    }

    @Test
    @DisplayName("renewing without the sales permission is refused")
    void permissionRequired() {
        org.mockito.BDDMockito.willThrow(new InsufficientScopeException("ORDER_CREATE", BRANCH))
                .given(permissionEvaluator).requirePermission(any(), eq("ORDER_CREATE"), any());

        assertThatThrownBy(() -> service.initiateRenewal(SOURCE, request()))
                .isInstanceOf(InsufficientScopeException.class);
        verify(orderService, never()).createOrder(any());
    }

    // ═══════════════════════════════════════════════════════════════════
    // Start date and overlap
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("AFTER_SOURCE_ENDS projects the new cycle to start when the old one finishes")
    void startsAfterSourceEnds() {
        OffsetDateTime until = OffsetDateTime.now().plusDays(20);
        given(membershipRepository.findByTenantIdAndId(TENANT, SOURCE))
                .willReturn(Optional.of(sourceMembership("active", until)));

        RenewalResponse response = service.initiateRenewal(SOURCE, request());

        assertThat(response.getProjectedStartAt()).isEqualTo(until);
        assertThat(response.getStartRule()).isEqualTo("AFTER_SOURCE_ENDS");
    }

    @Test
    @DisplayName("ON_ACTIVATION with overlap off is refused while the source still runs")
    void overlapRefusedWhenPolicyForbids() {
        policy(RenewalPolicy.StartRule.ON_ACTIVATION, false, null);

        assertThatThrownBy(() -> service.initiateRenewal(SOURCE, request()))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("RENEWAL_WOULD_OVERLAP");
        verify(orderService, never()).createOrder(any());
    }

    @Test
    @DisplayName("ON_ACTIVATION with overlap allowed goes through")
    void overlapAllowedByPolicy() {
        policy(RenewalPolicy.StartRule.ON_ACTIVATION, true, null);

        RenewalResponse response = service.initiateRenewal(SOURCE, request());

        assertThat(response.getProjectedStartAt()).isNull();
        verify(orderService).createOrder(any());
    }

    @Test
    @DisplayName("a renewal started too far ahead of expiry is refused")
    void tooEarlyRefused() {
        policy(RenewalPolicy.StartRule.AFTER_SOURCE_ENDS, false, 30);
        given(membershipRepository.findByTenantIdAndId(TENANT, SOURCE))
                .willReturn(Optional.of(sourceMembership("active", OffsetDateTime.now().plusDays(200))));

        assertThatThrownBy(() -> service.initiateRenewal(SOURCE, request()))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("RENEWAL_TOO_EARLY");
    }

    @Test
    @DisplayName("inside the renewal window it goes through")
    void insideWindowAllowed() {
        policy(RenewalPolicy.StartRule.AFTER_SOURCE_ENDS, false, 30);

        service.initiateRenewal(SOURCE, request());

        verify(orderService).createOrder(any());
    }
}
