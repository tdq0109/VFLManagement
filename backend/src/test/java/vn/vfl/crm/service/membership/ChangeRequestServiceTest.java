package vn.vfl.crm.service.membership;

import com.fasterxml.jackson.databind.ObjectMapper;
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
import vn.vfl.crm.dto.membership.ChangeRequestDecisionCommand;
import vn.vfl.crm.dto.membership.ChangeRequestResponse;
import vn.vfl.crm.dto.membership.ChangeRequestSubmitCommand;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipChangeRequest;
import vn.vfl.crm.entity.membership.MembershipParticipant;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.*;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.EffectiveGrant;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.security.authorization.ScopeLevel;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.membership.apply.ChangeRequestApplyHandler;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

/**
 * BE-09: typed change requests, the approval queue, and decisions that decide nothing about
 * the package itself.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ChangeRequestServiceTest {

    private static final Long TENANT = 1L;
    private static final Long BRANCH = 7L;
    private static final Long OTHER_BRANCH = 8L;
    private static final Long MEMBERSHIP = 1001L;
    private static final Long REQUEST = 300L;
    private static final Long REQUESTER = 99L;
    private static final Long APPROVER = 77L;
    private static final OffsetDateTime PKG_VERSION =
            OffsetDateTime.of(2026, 9, 1, 10, 0, 0, 0, ZoneOffset.ofHours(7));
    private static final OffsetDateTime REQ_VERSION =
            OffsetDateTime.of(2026, 9, 15, 14, 30, 0, 0, ZoneOffset.ofHours(7));

    @Mock private MembershipChangeRequestRepository changeRequestRepository;

    @Mock private vn.vfl.crm.service.sales.PhiYeuCauService phiYeuCau;
    @Mock private MembershipRepository membershipRepository;
    @Mock private MembershipParticipantRepository participantRepository;
    @Mock private CustomerRepository customerRepository;
    @Mock private ProductVersionRepository productVersionRepository;
    @Mock private UserRepository userRepository;
    @Mock private PermissionEvaluator permissionEvaluator;
    @Mock private AuditService auditService;

    private ChangeRequestService service;

    @org.mockito.Mock private vn.vfl.crm.service.membership.transfer.TransferPolicyProvider transferPolicyProvider;
    @org.mockito.Mock private vn.vfl.crm.service.membership.transfer.NguoiNhanChuyenNhuong nguoiNhan;
    @org.mockito.Mock private vn.vfl.crm.service.customer.CustomerService customerService;
    @org.mockito.Mock private vn.vfl.crm.service.sales.contract.phuluc.ContractAddendumService addendumService;
    @org.mockito.Mock private ChangeRequestApplyHandler applyHandler;

    @BeforeEach
    void setUp() {
        service = new ChangeRequestService(changeRequestRepository, membershipRepository,
                participantRepository, customerRepository, productVersionRepository,
                userRepository, permissionEvaluator, auditService,
                new MembershipDtoMapper(), new ObjectMapper(),
                transferPolicyProvider, nguoiNhan, customerService, addendumService,
                List.of(applyHandler));
        // Đợt F: đơn phí theo yêu cầu (ORD-06) — mặc định chưa có đơn phí nào.
        org.springframework.test.util.ReflectionTestUtils.setField(service, "phiYeuCau", phiYeuCau);
        /* P05 đã cấu hình, không thu phí — mặc định cho các ca chuyển nhượng; ca nào cần khác
           thì tự stub lại. */
        org.mockito.Mockito.lenient().when(transferPolicyProvider.forTenant(org.mockito.ArgumentMatchers.any()))
                .thenReturn(java.util.Optional.of(new vn.vfl.crm.service.membership.transfer.TransferPolicy(
                        false, vn.vfl.crm.service.membership.transfer.TransferPolicy.FutureBookingHandling.LEAVE_WITH_OUTGOING,
                        false)));

        authenticate(REQUESTER);
        given(permissionEvaluator.hasPermission(any(), anyString(), any())).willReturn(true);
        given(permissionEvaluator.hasPermission(any(), eq(ChangeRequestService.PERM_SELF_APPROVE), any()))
                .willReturn(false);
        given(permissionEvaluator.resolveEffectiveGrants(any())).willReturn(List.of(
                new EffectiveGrant("PACKAGE_CHANGE_REQUEST", ScopeLevel.BRANCH, BRANCH, "LEADER")));
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP))
                .willReturn(Optional.of(membership()));
        given(changeRequestRepository.findByTenantIdAndIdempotencyKey(anyLong(), anyString()))
                .willReturn(Optional.empty());
        given(changeRequestRepository.countByTenantIdAndMembershipIdAndStatusIn(
                anyLong(), anyLong(), any())).willReturn(0L);
        given(changeRequestRepository.save(any(MembershipChangeRequest.class))).willAnswer(i -> {
            MembershipChangeRequest cr = i.getArgument(0);
            if (cr.getId() == null) {
                cr.setId(REQUEST);
            }
            return cr;
        });
        given(userRepository.getReferenceById(anyLong()))
                .willAnswer(i -> User.builder().id(i.getArgument(0)).build());
        given(applyHandler.requestType()).willReturn("transfer");
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private void authenticate(Long userId) {
        TenantUserPrincipal principal = new TenantUserPrincipal(
                userId, "u" + userId + "@vfl.vn", "x", true,
                List.of(new TenantUserPrincipal.TenantInfo(TENANT, "VFL", "VFL")),
                TENANT, "VFL", Set.of("LEADER"), Set.of(), Map.of(BRANCH, Set.of("LEADER")));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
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
        /* Bug log #39: only PT packages can be extended — the shared fixture is a PT package. */
        vn.vfl.crm.entity.product.Product product = new vn.vfl.crm.entity.product.Product();
        product.setProductType("pt_package");
        ProductVersion pv = new ProductVersion();
        pv.setProduct(product);
        OrderItem item = OrderItem.builder().id(500L).tenant(tenant()).order(order).productVersion(pv)
                .descriptionSnapshot("Goi PT 24 buoi").build();
        return Membership.builder().id(MEMBERSHIP).tenant(tenant()).orderItem(item)
                .membershipNo("MEM-001042").status("active")
                .validUntil(OffsetDateTime.of(2027, 2, 1, 0, 0, 0, 0, ZoneOffset.ofHours(7)))
                .updatedAt(PKG_VERSION).build();
    }

    private MembershipChangeRequest request(String status, Long requestedBy) {
        return MembershipChangeRequest.builder().id(REQUEST).tenant(tenant())
                .membership(membership()).requestType("extension").status(status)
                .requestedBy(User.builder().id(requestedBy).build())
                .requestedAt(REQ_VERSION).effectiveAt(REQ_VERSION)
                .expectedMembershipUpdatedAt(PKG_VERSION)
                .reason("Gia han").proposal("{}").idempotencyKey("ext:1001:abc")
                .updatedAt(REQ_VERSION).build();
    }

    private ChangeRequestSubmitCommand extensionCommand() {
        return ChangeRequestSubmitCommand.builder()
                .requestType("extension").membershipId(MEMBERSHIP)
                .reason("Khach yeu cau gia han 3 thang")
                .expectedVersion(PKG_VERSION)
                .idempotencyKey("ext:1001:abc")
                .proposedValidUntil(OffsetDateTime.of(2027, 5, 1, 0, 0, 0, 0, ZoneOffset.ofHours(7)))
                .extensionReason("den-bu")
                .build();
    }

    // ═══════════════════════════════════════════════════════════════════
    // Typed validation
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("bug log #39: extension request on a non-PT package is refused and nothing is saved")
    void extensionOnlyForPtPackages() {
        Membership gym = membership();
        gym.getOrderItem().getProductVersion().getProduct().setProductType("membership");
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(gym));

        assertThatThrownBy(() -> service.submit(extensionCommand()))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> {
                    assertThat(((ProblemException) e).getCode()).isEqualTo("EXTENSION_PT_ONLY");
                    assertThat(((ProblemException) e).getStatus()).isEqualTo(409);
                });
        verify(changeRequestRepository, never()).save(any());
    }

    @Test
    @DisplayName("extension without a proposed date is a field error, not a constraint violation")
    void extensionNeedsDate() {
        ChangeRequestSubmitCommand cmd = extensionCommand();
        cmd.setProposedValidUntil(null);

        assertThatThrownBy(() -> service.submit(cmd))
                .isInstanceOf(FieldValidationException.class);
        verify(changeRequestRepository, never()).save(any());
    }

    @Test
    @DisplayName("transfer needs both the receiving customer and the participant replaced")
    void transferNeedsBothSides() {
        ChangeRequestSubmitCommand cmd = extensionCommand();
        cmd.setRequestType("transfer");
        cmd.setProposedValidUntil(null);

        assertThatThrownBy(() -> service.submit(cmd))
                .isInstanceOf(FieldValidationException.class);

        cmd.setNewCustomerId(901L);
        given(customerRepository.findByTenantIdAndId(TENANT, 901L))
                .willReturn(Optional.of(Customer.builder().id(901L).fullName("Nguoi nhan").build()));
        assertThatThrownBy(() -> service.submit(cmd))
                .isInstanceOf(FieldValidationException.class); // oldParticipantId still missing
        verify(changeRequestRepository, never()).save(any());
    }

    private ChangeRequestSubmitCommand transferCommand() {
        ChangeRequestSubmitCommand cmd = extensionCommand();
        cmd.setRequestType("transfer");
        cmd.setProposedValidUntil(null);
        cmd.setOldParticipantId(2001L);
        given(participantRepository.findByTenantIdAndMembershipId(TENANT, MEMBERSHIP))
                .willReturn(List.of(MembershipParticipant.builder().id(2001L).build()));
        return cmd;
    }

    @Test
    @DisplayName("charged transfers without a transfer fee product are refused when sent")
    void chargedTransferNeedsFeeProduct() {
        given(transferPolicyProvider.forTenant(any())).willReturn(Optional.of(
                new vn.vfl.crm.service.membership.transfer.TransferPolicy(false,
                        vn.vfl.crm.service.membership.transfer.TransferPolicy.FutureBookingHandling.LEAVE_WITH_OUTGOING,
                        true)));
        ChangeRequestSubmitCommand cmd = transferCommand();
        cmd.setNewCustomerId(901L);

        assertThatThrownBy(() -> service.submit(cmd))
                .isInstanceOf(FieldValidationException.class)
                .satisfies(e -> assertThat(((FieldValidationException) e).getErrors()).containsKey("transferFeeAmount"));
        verify(changeRequestRepository, never()).save(any());
    }

    @Test
    @DisplayName("charged transfers take the transfer fee product's price when no fee is typed")
    void chargedTransferPricedFromFeeProduct() {
        given(transferPolicyProvider.forTenant(any())).willReturn(Optional.of(
                new vn.vfl.crm.service.membership.transfer.TransferPolicy(false,
                        vn.vfl.crm.service.membership.transfer.TransferPolicy.FutureBookingHandling.LEAVE_WITH_OUTGOING,
                        true)));
        ProductVersion fee = ProductVersion.builder().listPriceGross(new java.math.BigDecimal("500000")).build();
        given(phiYeuCau.sanPhamPhi(eq(TENANT), eq("transfer"), any())).willReturn(Optional.of(fee));
        given(customerRepository.findByTenantIdAndId(TENANT, 901L))
                .willReturn(Optional.of(Customer.builder().id(901L).fullName("Nguoi nhan").build()));
        ChangeRequestSubmitCommand cmd = transferCommand();
        cmd.setNewCustomerId(901L);

        service.submit(cmd);

        ArgumentCaptor<MembershipChangeRequest> saved = ArgumentCaptor.forClass(MembershipChangeRequest.class);
        verify(changeRequestRepository).save(saved.capture());
        assertThat(saved.getValue().getTransferFeeAmount()).isEqualByComparingTo("500000");
        assertThat(saved.getValue().getTransferFeeReason()).isEqualTo("Phí dịch vụ chuyển nhượng");
    }

    @Test
    @DisplayName("người nhận MỚI: tạo hồ sơ khách tại CLB bán rồi gắn vào yêu cầu")
    void nguoiNhanMoiDuocTaoHoSo() {
        ChangeRequestSubmitCommand cmd = transferCommand();
        cmd.setNewRecipient(new ChangeRequestSubmitCommand.NguoiNhanMoi("Người Nhận Mới", "0915000001", null, null));
        var taoRa = new vn.vfl.crm.dto.customer.CustomerResponse();
        taoRa.setId(902L);
        given(customerService.create(any())).willReturn(taoRa);
        given(customerRepository.findByTenantIdAndId(TENANT, 902L))
                .willReturn(Optional.of(Customer.builder().id(902L).fullName("Người Nhận Mới").build()));

        service.submit(cmd);

        ArgumentCaptor<vn.vfl.crm.dto.customer.CreateCustomerRequest> tao =
                ArgumentCaptor.forClass(vn.vfl.crm.dto.customer.CreateCustomerRequest.class);
        verify(customerService).create(tao.capture());
        assertThat(tao.getValue().getFullName()).isEqualTo("Người Nhận Mới");
        assertThat(tao.getValue().getBranchId()).as("CLB bán gói").isNotNull();
        ArgumentCaptor<MembershipChangeRequest> saved = ArgumentCaptor.forClass(MembershipChangeRequest.class);
        verify(changeRequestRepository).save(saved.capture());
        assertThat(saved.getValue().getNewCustomer().getId()).isEqualTo(902L);
    }

    @Test
    @DisplayName("người nhận đang có gói còn hiệu lực: bị từ chối lúc gửi")
    void nguoiNhanConGoiBiTuChoi() {
        ChangeRequestSubmitCommand cmd = transferCommand();
        cmd.setNewCustomerId(901L);
        given(customerRepository.findByTenantIdAndId(TENANT, 901L))
                .willReturn(Optional.of(Customer.builder().id(901L).fullName("Dang tap").build()));
        org.mockito.Mockito.doThrow(new vn.vfl.crm.exception.PolicyViolationException(
                        "TRANSFER_RECIPIENT_HAS_ACTIVE_PACKAGE", "Người nhận đang có gói còn hiệu lực"))
                .when(nguoiNhan).kiemDuDieuKien(eq(TENANT), eq(901L), any());

        assertThatThrownBy(() -> service.submit(cmd))
                .hasMessageContaining("gói còn hiệu lực");
        verify(changeRequestRepository, never()).save(any());
    }

    @Test
    @DisplayName("transfer stores oldParticipantId in proposal and maps it back out")
    void transferRoundTripsOldParticipant() {
        ChangeRequestSubmitCommand cmd = extensionCommand();
        cmd.setRequestType("transfer");
        cmd.setProposedValidUntil(null);
        cmd.setNewCustomerId(901L);
        cmd.setOldParticipantId(2001L);
        cmd.setTransferFeeAmount(new java.math.BigDecimal("150000"));
        cmd.setTransferFeeReason("Phí chuyển nhượng nhập tay");

        given(customerRepository.findByTenantIdAndId(TENANT, 901L))
                .willReturn(Optional.of(Customer.builder().id(901L).fullName("Nguoi nhan").build()));
        given(participantRepository.findByTenantIdAndMembershipId(TENANT, MEMBERSHIP))
                .willReturn(List.of(MembershipParticipant.builder().id(2001L).build()));

        ChangeRequestResponse response = service.submit(cmd);

        ArgumentCaptor<MembershipChangeRequest> saved =
                ArgumentCaptor.forClass(MembershipChangeRequest.class);
        verify(changeRequestRepository).save(saved.capture());
        // The column does not exist, so it lives in the JSONB payload...
        assertThat(saved.getValue().getProposal()).contains("oldParticipantId").contains("2001");
        assertThat(saved.getValue().getNewCustomer().getId()).isEqualTo(901L);
        assertThat(saved.getValue().getOldParticipant().getId()).isEqualTo(2001L);
        assertThat(saved.getValue().getTransferFeeAmount()).isEqualByComparingTo("150000.00");
        assertThat(saved.getValue().getTransferFeeReason()).isEqualTo("Phí chuyển nhượng nhập tay");
        // ...and is read back out, closing the gap BE-02 had to report as always-null.
        assertThat(response.getOldParticipantId()).isEqualTo("2001");
    }

    @Test
    @DisplayName("transfer to a participant outside the package is a field error")
    void transferParticipantMustBelongToPackage() {
        ChangeRequestSubmitCommand cmd = extensionCommand();
        cmd.setRequestType("transfer");
        cmd.setProposedValidUntil(null);
        cmd.setNewCustomerId(901L);
        cmd.setOldParticipantId(9999L);
        given(customerRepository.findByTenantIdAndId(TENANT, 901L))
                .willReturn(Optional.of(Customer.builder().id(901L).build()));
        given(participantRepository.findByTenantIdAndMembershipId(TENANT, MEMBERSHIP))
                .willReturn(List.of(MembershipParticipant.builder().id(2001L).build()));

        assertThatThrownBy(() -> service.submit(cmd))
                .isInstanceOf(FieldValidationException.class);
    }

    @Test
    @DisplayName("upgrade needs a target product version, resolved inside the tenant")
    void upgradeNeedsTarget() {
        ChangeRequestSubmitCommand cmd = extensionCommand();
        cmd.setRequestType("upgrade");
        cmd.setProposedValidUntil(null);

        assertThatThrownBy(() -> service.submit(cmd)).isInstanceOf(FieldValidationException.class);

        cmd.setTargetProductVersionId(40L);
        given(productVersionRepository.findById(40L)).willReturn(Optional.of(
                ProductVersion.builder().id(40L).tenant(tenant()).build()));

        ChangeRequestResponse response = service.submit(cmd);
        assertThat(response.getTargetProductVersionId()).isEqualTo("40");
    }

    @Test
    @DisplayName("a product version from another tenant is rejected")
    void upgradeTargetFromAnotherTenantRejected() {
        Tenant other = new Tenant();
        other.setId(2L);
        ChangeRequestSubmitCommand cmd = extensionCommand();
        cmd.setRequestType("upgrade");
        cmd.setProposedValidUntil(null);
        cmd.setTargetProductVersionId(40L);
        given(productVersionRepository.findById(40L)).willReturn(Optional.of(
                ProductVersion.builder().id(40L).tenant(other).build()));

        assertThatThrownBy(() -> service.submit(cmd)).isInstanceOf(FieldValidationException.class);
    }

    @Test
    @DisplayName("an unknown request type is rejected")
    void unknownTypeRejected() {
        ChangeRequestSubmitCommand cmd = extensionCommand();
        cmd.setRequestType("renewal");

        assertThatThrownBy(() -> service.submit(cmd)).isInstanceOf(FieldValidationException.class);
    }

    // ═══════════════════════════════════════════════════════════════════
    // Version and idempotency
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("expectedMembershipUpdatedAt is the package version the client read, not now()")
    void expectedVersionComesFromTheClient() {
        service.submit(extensionCommand());

        ArgumentCaptor<MembershipChangeRequest> saved =
                ArgumentCaptor.forClass(MembershipChangeRequest.class);
        verify(changeRequestRepository).save(saved.capture());
        assertThat(saved.getValue().getExpectedMembershipUpdatedAt()).isEqualTo(PKG_VERSION);
        assertThat(saved.getValue().getExpectedMembershipUpdatedAt())
                .as("the pre-BE-09 code stored now(), which made the column useless")
                .isNotEqualTo(saved.getValue().getRequestedAt());
    }

    @Test
    @DisplayName("the client's idempotency key is stored, not a server-generated UUID")
    void clientKeyIsStored() {
        service.submit(extensionCommand());

        ArgumentCaptor<MembershipChangeRequest> saved =
                ArgumentCaptor.forClass(MembershipChangeRequest.class);
        verify(changeRequestRepository).save(saved.capture());
        assertThat(saved.getValue().getIdempotencyKey()).isEqualTo("ext:1001:abc");
    }

    @Test
    @DisplayName("a retry returns the earlier request and creates nothing")
    void retryReturnsExisting() {
        given(changeRequestRepository.findByTenantIdAndIdempotencyKey(TENANT, "ext:1001:abc"))
                .willReturn(Optional.of(request("requested", REQUESTER)));

        ChangeRequestResponse response = service.submit(extensionCommand());

        assertThat(response.getId()).isEqualTo("300");
        verify(changeRequestRepository, never()).save(any());
    }

    @Test
    @DisplayName("the same key for a different package is a 409")
    void sameKeyDifferentTargetIsConflict() {
        MembershipChangeRequest other = request("requested", REQUESTER);
        other.getMembership().setId(2002L);
        given(changeRequestRepository.findByTenantIdAndIdempotencyKey(TENANT, "ext:1001:abc"))
                .willReturn(Optional.of(other));

        assertThatThrownBy(() -> service.submit(extensionCommand()))
                .isInstanceOf(IdempotencyConflictException.class);
    }

    @Test
    @DisplayName("only one open request per package, and the lock precedes the check")
    void onlyOneOpenRequest() {
        given(changeRequestRepository.countByTenantIdAndMembershipIdAndStatusIn(
                eq(TENANT), eq(MEMBERSHIP), any())).willReturn(1L);

        assertThatThrownBy(() -> service.submit(extensionCommand()))
                .isInstanceOf(StateConflictException.class)
                .extracting(e -> ((StateConflictException) e).getCode())
                .isEqualTo("REQUEST_ALREADY_OPEN");
    }

    @Test
    @DisplayName("the package is locked before the open-request check")
    void lockPrecedesOpenCheck() {
        service.submit(extensionCommand());

        var order = inOrder(changeRequestRepository);
        order.verify(changeRequestRepository).lockMembershipRequests(anyInt(), eq(MEMBERSHIP));
        order.verify(changeRequestRepository)
                .countByTenantIdAndMembershipIdAndStatusIn(eq(TENANT), eq(MEMBERSHIP), any());
    }

    // ═══════════════════════════════════════════════════════════════════
    // Tenant / scope
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("a package from another tenant is not found")
    void packageFromAnotherTenantNotFound() {
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.submit(extensionCommand()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("a request for a package outside the caller's branch is not found")
    void requestOutsideBranchNotFound() {
        given(changeRequestRepository.findByTenantIdAndId(TENANT, REQUEST))
                .willReturn(Optional.of(request("requested", REQUESTER)));
        given(permissionEvaluator.hasPermission(any(), anyString(), any())).willReturn(false);

        assertThatThrownBy(() -> service.getById(REQUEST))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("the queue is restricted to granted branches in BOTH rows and total")
    void queueIsScoped() {
        given(changeRequestRepository.findQueue(anyLong(), any(), any(), any(), any()))
                .willReturn(new PageImpl<>(List.of(request("requested", REQUESTER)),
                        PageRequest.of(0, 20), 1));

        service.list("requested", null, PageRequest.of(0, 20));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<Long>> branches = ArgumentCaptor.forClass(Collection.class);
        verify(changeRequestRepository).findQueue(eq(TENANT), eq("requested"), isNull(),
                branches.capture(), any());
        // Restricting inside the query means the TOTAL cannot leak another club's queue either.
        assertThat(branches.getValue()).containsExactly(BRANCH);
    }

    @Test
    @DisplayName("a caller with no grant anywhere is denied, not shown an empty queue")
    void noGrantMeansDenied() {
        given(permissionEvaluator.resolveEffectiveGrants(any())).willReturn(List.of());

        assertThatThrownBy(() -> service.list(null, null, PageRequest.of(0, 20)))
                .isInstanceOf(InsufficientScopeException.class);
        verify(changeRequestRepository, never()).findQueue(anyLong(), any(), any(), any(), any());
    }

    // ═══════════════════════════════════════════════════════════════════
    // Decisions
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("approve records a decision and does NOT change the package")
    void approveDoesNotApply() {
        MembershipChangeRequest cr = request("requested", REQUESTER);
        Membership pkg = cr.getMembership();
        OffsetDateTime validUntilBefore = pkg.getValidUntil();
        given(changeRequestRepository.findByTenantIdAndId(TENANT, REQUEST)).willReturn(Optional.of(cr));
        authenticate(APPROVER);

        ChangeRequestResponse response = service.approve(REQUEST,
                ChangeRequestDecisionCommand.builder().reason("Duyet").build());

        assertThat(response.getStatus()).isEqualTo("approved");
        assertThat(cr.getDecidedBy().getId()).isEqualTo(APPROVER);
        assertThat(cr.getDecidedAt()).isNotNull();
        // The package is untouched: applying is HV10's job.
        assertThat(pkg.getValidUntil()).isEqualTo(validUntilBefore);
        assertThat(cr.getAppliedAt()).isNull();
        assertThat(cr.getAppliedChange()).isNull();
        verify(membershipRepository, never()).save(any());
    }

    @Test
    @DisplayName("nothing in this service can produce an 'applied' status")
    void nothingProducesApplied() {
        MembershipChangeRequest cr = request("requested", REQUESTER);
        given(changeRequestRepository.findByTenantIdAndId(TENANT, REQUEST)).willReturn(Optional.of(cr));
        authenticate(APPROVER);

        service.approve(REQUEST, ChangeRequestDecisionCommand.builder().reason("Duyet").build());

        // ck_..._5 ties 'applied' to a real membership_changes row; no fake applied is possible.
        assertThat(cr.getStatus()).isNotEqualTo("applied");
    }

    @Test
    @DisplayName("the requester cannot approve their own request")
    void selfApprovalForbidden() {
        given(changeRequestRepository.findByTenantIdAndId(TENANT, REQUEST))
                .willReturn(Optional.of(request("requested", REQUESTER)));
        authenticate(REQUESTER); // same person who submitted

        assertThatThrownBy(() -> service.approve(REQUEST,
                ChangeRequestDecisionCommand.builder().reason("Tu duyet").build()))
                // Đợt C: 403 mã SRS SELF_APPROVAL_NOT_ALLOWED (BR-29).
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> {
                    assertThat(((ProblemException) e).getStatus()).isEqualTo(403);
                    assertThat(((ProblemException) e).getCode()).isEqualTo("SELF_APPROVAL_NOT_ALLOWED");
                });
        verify(changeRequestRepository, never()).save(any());
    }

    @Test
    @DisplayName("V67: có quyền tự duyệt thì người gửi duyệt được yêu cầu của mình")
    void selfApprovalAllowedWithPermission() {
        MembershipChangeRequest cr = request("requested", REQUESTER);
        given(changeRequestRepository.findByTenantIdAndId(TENANT, REQUEST)).willReturn(Optional.of(cr));
        given(permissionEvaluator.hasPermission(any(), eq(ChangeRequestService.PERM_SELF_APPROVE), any()))
                .willReturn(true);
        authenticate(REQUESTER);

        service.approve(REQUEST, ChangeRequestDecisionCommand.builder().reason("Tu duyet").build());

        assertThat(cr.getStatus()).isEqualTo("approved");
    }

    // ── MEM-09 (v2.1 · QĐ11): lý do gia hạn và hạn mức tự duyệt RV-T27 ──────────────

    private MembershipChangeRequest giaHan(String lyDo, int soNgay, Long requestedBy) {
        MembershipChangeRequest r = request("requested", requestedBy);
        r.setExtensionReason(lyDo);
        r.setProposedValidUntil(membership().getValidUntil().plusDays(soNgay));
        return r;
    }

    @Test
    @DisplayName("gia hạn thiếu lý do thì REASON_REQUIRED, không lưu")
    void giaHanThieuLyDo() {
        ChangeRequestSubmitCommand cmd = extensionCommand();
        cmd.setExtensionReason(null);
        assertThatThrownBy(() -> service.submit(cmd))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getCode()).isEqualTo("REASON_REQUIRED"));
        verify(changeRequestRepository, never()).save(any());
    }

    @Test
    @DisplayName("gia hạn miễn phí trong hạn mức (5 ≤ 7 ngày): Quản lý CLB tự duyệt được")
    void giaHanTrongHanMucTuDuyet() {
        given(changeRequestRepository.findByTenantIdAndId(TENANT, REQUEST))
                .willReturn(Optional.of(giaHan("den_bu", 5, REQUESTER)));
        authenticate(REQUESTER);

        ChangeRequestResponse r = service.approve(REQUEST, ChangeRequestDecisionCommand.builder().reason("Đền bù").build());
        assertThat(r.getStatus()).isEqualTo("approved");
        assertThat(r.getExtensionDays()).isEqualTo(5);
        assertThat(r.getExtensionReason()).isEqualTo("den-bu");
    }

    @Test
    @DisplayName("gia hạn miễn phí vượt hạn mức: thiếu quyền Ban điều hành thì EXTENSION_LIMIT_EXCEEDED")
    void giaHanVuotHanMuc() {
        given(changeRequestRepository.findByTenantIdAndId(TENANT, REQUEST))
                .willReturn(Optional.of(giaHan("cham_soc", 10, REQUESTER)));
        authenticate(APPROVER);
        given(permissionEvaluator.hasPermission(any(), eq(GiaHanLuat.PERM_BAN_DIEU_HANH), any())).willReturn(false);

        assertThatThrownBy(() -> service.approve(REQUEST, ChangeRequestDecisionCommand.builder().build()))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getCode()).isEqualTo("EXTENSION_LIMIT_EXCEEDED"));
        verify(changeRequestRepository, never()).save(any());
    }

    @Test
    @DisplayName("gia hạn có phí (khách mua thêm ngày) không được tự duyệt")
    void giaHanCoPhiKhongTuDuyet() {
        given(changeRequestRepository.findByTenantIdAndId(TENANT, REQUEST))
                .willReturn(Optional.of(giaHan("mua_them", 3, REQUESTER)));
        authenticate(REQUESTER);

        assertThatThrownBy(() -> service.approve(REQUEST, ChangeRequestDecisionCommand.builder().build()))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getCode()).isEqualTo("SELF_APPROVAL_NOT_ALLOWED"));
    }

    @Test
    @DisplayName("approving needs its own permission, separate from requesting")
    void approvalNeedsItsOwnPermission() {
        given(changeRequestRepository.findByTenantIdAndId(TENANT, REQUEST))
                .willReturn(Optional.of(request("requested", REQUESTER)));
        authenticate(APPROVER);
        given(permissionEvaluator.hasPermission(any(), eq(ChangeRequestService.PERM_APPROVE), any()))
                .willReturn(false);
        org.mockito.BDDMockito.willThrow(
                        new InsufficientScopeException(ChangeRequestService.PERM_APPROVE, BRANCH))
                .given(permissionEvaluator)
                .requirePermission(any(), eq(ChangeRequestService.PERM_APPROVE), any());

        assertThatThrownBy(() -> service.approve(REQUEST, null))
                .isInstanceOf(InsufficientScopeException.class);
        verify(changeRequestRepository, never()).save(any());
    }

    @Test
    @DisplayName("double approve is idempotent, not a second decision")
    void doubleApproveIsIdempotent() {
        MembershipChangeRequest cr = request("approved", REQUESTER);
        cr.setDecidedBy(User.builder().id(APPROVER).build());
        cr.setDecidedAt(REQ_VERSION);
        given(changeRequestRepository.findByTenantIdAndId(TENANT, REQUEST)).willReturn(Optional.of(cr));
        authenticate(APPROVER);

        service.approve(REQUEST, ChangeRequestDecisionCommand.builder().reason("Duyet lai").build());

        assertThat(cr.getDecidedAt()).isEqualTo(REQ_VERSION);
        verify(changeRequestRepository, never()).save(any());
    }

    @Test
    @DisplayName("a rejected request cannot then be approved")
    void decidedRequestCannotBeRedecided() {
        given(changeRequestRepository.findByTenantIdAndId(TENANT, REQUEST))
                .willReturn(Optional.of(request("rejected", REQUESTER)));
        authenticate(APPROVER);

        assertThatThrownBy(() -> service.approve(REQUEST, null))
                .isInstanceOf(StateConflictException.class);
    }

    @Test
    @DisplayName("rejecting requires a reason — the column is NOT NULL for a rejected row")
    void rejectionRequiresReason() {
        given(changeRequestRepository.findByTenantIdAndId(TENANT, REQUEST))
                .willReturn(Optional.of(request("requested", REQUESTER)));
        authenticate(APPROVER);

        assertThatThrownBy(() -> service.reject(REQUEST, null))
                .isInstanceOf(FieldValidationException.class);
        verify(changeRequestRepository, never()).save(any());
    }

    @Test
    @DisplayName("a stale expectedVersion blocks the decision")
    void staleVersionBlocksDecision() {
        given(changeRequestRepository.findByTenantIdAndId(TENANT, REQUEST))
                .willReturn(Optional.of(request("requested", REQUESTER)));
        authenticate(APPROVER);

        assertThatThrownBy(() -> service.approve(REQUEST,
                ChangeRequestDecisionCommand.builder()
                        .reason("Duyet").expectedVersion(REQ_VERSION.minusHours(1)).build()))
                .isInstanceOf(StaleVersionException.class);
        verify(changeRequestRepository, never()).save(any());
    }

    // ═══════════════════════════════════════════════════════════════════
    // Cancel
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("a requested or approved request can be cancelled; an applied one cannot")
    void cancelByState() {
        given(changeRequestRepository.findByTenantIdAndId(TENANT, REQUEST))
                .willReturn(Optional.of(request("requested", REQUESTER)));
        assertThat(service.cancel(REQUEST, null).getStatus()).isEqualTo("cancelled");

        given(changeRequestRepository.findByTenantIdAndId(TENANT, REQUEST))
                .willReturn(Optional.of(request("approved", REQUESTER)));
        assertThat(service.cancel(REQUEST, null).getStatus()).isEqualTo("cancelled");

        given(changeRequestRepository.findByTenantIdAndId(TENANT, REQUEST))
                .willReturn(Optional.of(request("applied", REQUESTER)));
        assertThatThrownBy(() -> service.cancel(REQUEST, null))
                .isInstanceOf(StateConflictException.class)
                .extracting(e -> ((StateConflictException) e).getCode())
                .isEqualTo("CHANGE_REQUEST_APPLIED");
    }

    // ═══════════════════════════════════════════════════════════════════
    // Preview and allowedActions
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("preview shows before/after and withholds money without finance permission")
    void previewMasksFinance() {
        given(changeRequestRepository.findByTenantIdAndId(TENANT, REQUEST))
                .willReturn(Optional.of(request("requested", REQUESTER)));
        given(permissionEvaluator.hasPermission(any(), eq("MEMBER_FINANCE_READ"), any()))
                .willReturn(false);

        var preview = service.getById(REQUEST).getPreview();

        assertThat(preview.getCurrentValidUntil()).isNotNull();
        assertThat(preview.getFinanceMasked()).isTrue();
        assertThat(preview.getPriceDifference()).isNull();
        // SRS v2.1: gia hạn đã có luật tiền (MEM-09 — phí qua đơn phí), không còn "chờ P05".
        assertThat(preview.getImpactPolicyBlocked()).isFalse();
    }

    @Test
    @DisplayName("preview chuyển nhượng không báo thiếu P05 khi policy đã cấu hình")
    void transferPreviewReflectsConfiguredPolicy() {
        MembershipChangeRequest transfer = request("requested", REQUESTER);
        transfer.setRequestType("transfer");
        given(changeRequestRepository.findByTenantIdAndId(TENANT, REQUEST))
                .willReturn(Optional.of(transfer));

        var preview = service.getById(REQUEST).getPreview();

        assertThat(preview.getImpactPolicyBlocked()).isFalse();
    }

    @Test
    @DisplayName("allowedActions offers apply for an approved type with a registered handler")
    void applyIsOfferedForSupportedApprovedType() {
        MembershipChangeRequest approved = request("approved", REQUESTER);
        approved.setRequestType("transfer");
        given(changeRequestRepository.findByTenantIdAndId(TENANT, REQUEST))
                .willReturn(Optional.of(approved));

        var actions = service.getById(REQUEST).getAllowedActions();

        assertThat(actions.get("apply").isAllowed()).isTrue();
        assertThat(actions.get("apply").getReason()).isNull();
        actions.values().forEach(a -> assertThat(a.isAllowed() || a.getReason() != null).isTrue());
    }

    @Test
    @DisplayName("allowedActions keeps apply unavailable when no handler owns the request type")
    void applyIsNotOfferedForUnsupportedType() {
        MembershipChangeRequest approved = request("approved", REQUESTER);
        approved.setRequestType("upgrade");
        given(changeRequestRepository.findByTenantIdAndId(TENANT, REQUEST))
                .willReturn(Optional.of(approved));

        var action = service.getById(REQUEST).getAllowedActions().get("apply");

        assertThat(action.isAllowed()).isFalse();
        assertThat(action.getReason()).isEqualTo("NOT_IMPLEMENTED");
    }

    @Test
    @DisplayName("allowedActions tells the requester they may not approve their own request")
    void allowedActionsReflectSelfApproval() {
        given(changeRequestRepository.findByTenantIdAndId(TENANT, REQUEST))
                .willReturn(Optional.of(request("requested", REQUESTER)));
        authenticate(REQUESTER);

        var actions = service.getById(REQUEST).getAllowedActions();

        assertThat(actions.get("approve").isAllowed()).isFalse();
        assertThat(actions.get("approve").getReason()).isEqualTo("SELF_APPROVAL_FORBIDDEN");
    }
}
