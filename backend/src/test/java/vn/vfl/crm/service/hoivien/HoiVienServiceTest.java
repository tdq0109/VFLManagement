package vn.vfl.crm.service.hoivien;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.hoivien.*;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.customer.CustomerBranch;
import vn.vfl.crm.entity.customer.Member;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.*;
import vn.vfl.crm.repository.BranchRepository;
import vn.vfl.crm.repository.CustomerBranchRepository;
import vn.vfl.crm.repository.CustomerRepository;
import vn.vfl.crm.repository.MemberRepository;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.EffectiveGrant;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.security.authorization.ScopeLevel;
import vn.vfl.crm.service.AuditService;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

/**
 * BE-03 behaviour: scope, masking, whitelist, status command.
 *
 * <p>Branch 7 is the caller's branch; branch 8 is another club in the same tenant; tenant 2 is
 * a different tenant entirely.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class HoiVienServiceTest {

    private static final Long TENANT = 1L;
    private static final Long MY_BRANCH = 7L;
    private static final Long OTHER_BRANCH = 8L;
    private static final OffsetDateTime NOW =
            OffsetDateTime.of(2026, 9, 18, 10, 0, 0, 0, ZoneOffset.ofHours(7));

    @Mock private MemberRepository memberRepository;
    @Mock private CustomerRepository customerRepository;
    @Mock private BranchRepository branchRepository;
    @Mock private CustomerBranchRepository customerBranchRepository;
    @Mock private PermissionEvaluator permissionEvaluator;
    @Mock private AuditService auditService;
    @Mock private MemberProvisioningService memberProvisioningService;
    @Mock private vn.vfl.crm.service.hoivien.policy.MemberCreationPolicyProvider memberCreationPolicyProvider;
    @Mock private vn.vfl.crm.repository.MembershipRepository membershipRepository;
    @Mock private vn.vfl.crm.service.customer.HoSoKhachService hoSoKhach;
    @Mock private HoiVienBoSungQuery boSungQuery;
    @Mock private HoiVienTakeCareService takeCareService;

    private MemberScopeResolver scopeResolver;
    private MemberContactMasker contactMasker;
    private HoiVienService service;

    @BeforeEach
    void setUp() {
        scopeResolver = new MemberScopeResolver(permissionEvaluator, customerBranchRepository,
                new vn.vfl.crm.security.authorization.BranchGrantResolver(permissionEvaluator));
        contactMasker = new MemberContactMasker(permissionEvaluator);
        service = new HoiVienService(memberRepository, customerRepository, branchRepository,
                scopeResolver, contactMasker, auditService, memberProvisioningService,
                memberCreationPolicyProvider, membershipRepository, boSungQuery, takeCareService);
        /* Đổi họ tên đi qua HoSoKhachService (luật SYS-06 dùng chung với màn khách hàng). Ở đây
           chỉ cần nó ghi tên mới; luật khoá tên sau hợp đồng có test riêng. */
        org.springframework.test.util.ReflectionTestUtils.setField(service, "hoSoKhach", hoSoKhach);
        org.mockito.Mockito.lenient().doAnswer(inv -> {
            Customer c = inv.getArgument(0);
            c.setFullName(inv.getArgument(1));
            return null;
        }).when(hoSoKhach).doiHoTen(any(), any(), any(), any());
        // No P01 setting unless a test says otherwise: absent must read as "refuse".
        when(memberCreationPolicyProvider.forTenant(any())).thenReturn(java.util.Optional.empty());
        // Nobody holds a package unless a test says so, so `chuaCoGoi` is true by default.
        when(membershipRepository.findCustomerIdsHoldingPackage(any(), any()))
                .thenReturn(java.util.Set.of());
        when(boSungQuery.cho(any(), any(), any())).thenReturn(java.util.Map.of());
        authenticateAt(MY_BRANCH);
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    // ── fixtures ────────────────────────────────────────────────────────

    private void authenticateAt(Long branchId) {
        TenantUserPrincipal principal = new TenantUserPrincipal(
                99L, "cs@vfl.vn", "x", true,
                List.of(new TenantUserPrincipal.TenantInfo(TENANT, "VFL", "VFL")),
                TENANT, "VFL", Set.of("STAFF"), Set.of(),
                Map.of(branchId, Set.of("STAFF")));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    /** Grant {@code permission} at {@code branchIds} only — never tenant-wide. */
    private void grantAtBranches(String permission, Long... branchIds) {
        List<EffectiveGrant> grants = new ArrayList<>(existingGrants());
        for (Long branchId : branchIds) {
            grants.add(new EffectiveGrant(permission, ScopeLevel.BRANCH, branchId, "STAFF"));
        }
        given(permissionEvaluator.resolveEffectiveGrants(any())).willReturn(grants);
        for (Long branchId : branchIds) {
            given(permissionEvaluator.hasPermission(any(), eq(permission), eq(branchId))).willReturn(true);
        }
    }

    private List<EffectiveGrant> existingGrants() {
        List<EffectiveGrant> current = permissionEvaluator.resolveEffectiveGrants(null);
        return current != null ? new ArrayList<>(current) : new ArrayList<>();
    }

    private Branch branch(Long id, String name) {
        Tenant tenant = new Tenant();
        tenant.setId(TENANT);
        Branch b = new Branch();
        b.setId(id);
        b.setTenant(tenant);
        b.setName(name);
        return b;
    }

    private Member member(Long id, Long homeBranchId) {
        Tenant tenant = new Tenant();
        tenant.setId(TENANT);
        Customer customer = Customer.builder().id(500L + id).tenant(tenant)
                .customerCode("KH-0500").fullName("Nguyen Van A")
                .phone("0912345678").email("nguyenvana@example.com")
                .gender("nam").dateOfBirth(LocalDate.of(1995, 3, 14)).build();
        return Member.builder().id(id).tenant(tenant).customer(customer)
                .memberCode("HV-%04d".formatted(id)).homeBranch(branch(homeBranchId, "CLB " + homeBranchId))
                .joinedAt(NOW).status("active").updatedAt(NOW).build();
    }

    // ═══════════════════════════════════════════════════════════════════
    // Scope
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("list without locationId is still scoped — it never runs unfiltered")
    void listWithoutLocationIdIsScoped() {
        grantAtBranches(MemberScopeResolver.PERM_VIEW, MY_BRANCH);
        given(memberRepository.search(anyLong(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .willReturn(new PageImpl<>(List.of(), Pageable.ofSize(20), 0));

        service.list(null, null, null, 1, 20);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<Long>> filter = ArgumentCaptor.forClass(Collection.class);
        verify(memberRepository).search(eq(TENANT), isNull(), isNull(), filter.capture(), any(), any(), any(), any(), any(), any(), any());
        assertThat(filter.getValue())
                .as("no locationId must not mean 'all branches'")
                .containsExactly(MY_BRANCH);
    }

    @Test
    @DisplayName("asking for a branch the caller has no grant at is 403, not an empty page")
    void listAtForbiddenBranchIsDenied() {
        grantAtBranches(MemberScopeResolver.PERM_VIEW, MY_BRANCH);

        assertThatThrownBy(() -> service.list(null, null, String.valueOf(OTHER_BRANCH), 1, 20))
                .isInstanceOf(InsufficientScopeException.class);
        verify(memberRepository, never()).search(anyLong(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("a role at branch A grants nothing at branch B")
    void branchRoleDoesNotCrossBranches() {
        grantAtBranches(MemberScopeResolver.PERM_VIEW, MY_BRANCH);
        Member atOtherBranch = member(10L, OTHER_BRANCH);
        given(memberRepository.findByTenantIdAndId(TENANT, 10L)).willReturn(Optional.of(atOtherBranch));
        given(customerBranchRepository.findByTenantIdAndCustomerId(eq(TENANT), anyLong()))
                .willReturn(List.of());

        // Reported as 404: the endpoint must not confirm that the id exists elsewhere.
        assertThatThrownBy(() -> service.getById(10L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("scope follows an approved customer-branch relation, not just home branch")
    void scopeFollowsCustomerBranchRelation() {
        grantAtBranches(MemberScopeResolver.PERM_VIEW, MY_BRANCH);
        Member atOtherBranch = member(11L, OTHER_BRANCH);

        CustomerBranch relation = new CustomerBranch();
        relation.setBranch(branch(MY_BRANCH, "CLB 7"));
        relation.setCustomer(atOtherBranch.getCustomer());
        given(memberRepository.findByTenantIdAndId(TENANT, 11L)).willReturn(Optional.of(atOtherBranch));
        given(customerBranchRepository.findByTenantIdAndCustomerId(eq(TENANT), anyLong()))
                .willReturn(List.of(relation));

        HoiVienResponse response = service.getById(11L);

        assertThat(response.getId()).isEqualTo("11");
    }

    @Test
    @DisplayName("an archived customer-branch relation does not grant scope")
    void archivedRelationDoesNotGrantScope() {
        grantAtBranches(MemberScopeResolver.PERM_VIEW, MY_BRANCH);
        Member atOtherBranch = member(12L, OTHER_BRANCH);

        CustomerBranch archived = new CustomerBranch();
        archived.setBranch(branch(MY_BRANCH, "CLB 7"));
        archived.setCustomer(atOtherBranch.getCustomer());
        archived.setArchivedAt(NOW);
        given(memberRepository.findByTenantIdAndId(TENANT, 12L)).willReturn(Optional.of(atOtherBranch));
        given(customerBranchRepository.findByTenantIdAndCustomerId(eq(TENANT), anyLong()))
                .willReturn(List.of(archived));

        assertThatThrownBy(() -> service.getById(12L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("an id belonging to another tenant is not found")
    void idFromAnotherTenantIsNotFound() {
        grantAtBranches(MemberScopeResolver.PERM_VIEW, MY_BRANCH);
        given(memberRepository.findByTenantIdAndId(TENANT, 777L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.getById(777L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("holding MEMBER_VIEW at no branch denies rather than returning an empty page")
    void noGrantAnywhereIsDenied() {
        given(permissionEvaluator.resolveEffectiveGrants(any())).willReturn(List.of());

        assertThatThrownBy(() -> service.list(null, null, null, 1, 20))
                .isInstanceOf(InsufficientScopeException.class);
    }

    // ═══════════════════════════════════════════════════════════════════
    // Masking
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("contacts are masked in the backend when contact-read is not granted")
    void contactsMaskedWithoutPermission() {
        grantAtBranches(MemberScopeResolver.PERM_VIEW, MY_BRANCH);
        Member m = member(20L, MY_BRANCH);
        given(memberRepository.findByTenantIdAndId(TENANT, 20L)).willReturn(Optional.of(m));
        given(customerBranchRepository.findByTenantIdAndCustomerId(eq(TENANT), anyLong()))
                .willReturn(List.of());

        HoiVienResponse response = service.getById(20L);

        assertThat(response.getSoDienThoai()).isEqualTo("0912***678");
        assertThat(response.getEmail()).isEqualTo("n***@example.com");
        assertThat(response.getContactMasked()).isTrue();
        // The real values must never leave the service.
        assertThat(response.getSoDienThoai()).isNotEqualTo("0912345678");
        assertThat(response.getEmail()).doesNotContain("nguyenvana");
    }

    @Test
    @DisplayName("contacts are unmasked for a caller granted contact-read at the member's branch")
    void contactsUnmaskedWithPermission() {
        grantAtBranches(MemberScopeResolver.PERM_VIEW, MY_BRANCH);
        given(permissionEvaluator.hasPermission(any(), eq(MemberContactMasker.PERM_CONTACT_READ),
                eq(MY_BRANCH))).willReturn(true);
        Member m = member(21L, MY_BRANCH);
        given(memberRepository.findByTenantIdAndId(TENANT, 21L)).willReturn(Optional.of(m));
        given(customerBranchRepository.findByTenantIdAndCustomerId(eq(TENANT), anyLong()))
                .willReturn(List.of());

        HoiVienResponse response = service.getById(21L);

        assertThat(response.getSoDienThoai()).isEqualTo("0912345678");
        assertThat(response.getEmail()).isEqualTo("nguyenvana@example.com");
        assertThat(response.getContactMasked()).isNull();
    }

    @Test
    @DisplayName("contact-read at another branch does not unmask this member")
    void contactReadAtAnotherBranchDoesNotUnmask() {
        grantAtBranches(MemberScopeResolver.PERM_VIEW, MY_BRANCH);
        given(permissionEvaluator.hasPermission(any(), eq(MemberContactMasker.PERM_CONTACT_READ),
                eq(OTHER_BRANCH))).willReturn(true);
        Member m = member(22L, MY_BRANCH);
        given(memberRepository.findByTenantIdAndId(TENANT, 22L)).willReturn(Optional.of(m));
        given(customerBranchRepository.findByTenantIdAndCustomerId(eq(TENANT), anyLong()))
                .willReturn(List.of());

        assertThat(service.getById(22L).getSoDienThoai()).isEqualTo("0912***678");
    }

    @Test
    @DisplayName("masking keeps a recognisable shape without revealing the value")
    void maskShapes() {
        assertThat(contactMasker.maskPhone("0912345678")).isEqualTo("0912***678");
        assertThat(contactMasker.maskPhone("0912")).isEqualTo("***");
        assertThat(contactMasker.maskPhone(null)).isNull();
        assertThat(contactMasker.maskEmail("an@vfl.vn")).isEqualTo("a***@vfl.vn");
        assertThat(contactMasker.maskEmail("no-at-sign")).isEqualTo("***");
    }

    // ═══════════════════════════════════════════════════════════════════
    // Update
    // ═══════════════════════════════════════════════════════════════════

    private HoiVienUpdateRequest validUpdate() {
        return HoiVienUpdateRequest.builder()
                .hoTen("Nguyen Van B").soDienThoai("0987654321")
                .email("b@example.com").gioiTinh("nam").ngaySinh("1990-01-31")
                .locationId(String.valueOf(MY_BRANCH)).ghiChu("ghi chu")
                // SYS-06 / SYS-15: đổi giá trị định danh đang có thì phải kèm lý do.
                .lyDo("Khách cập nhật thông tin").build();
    }

    @Test
    @DisplayName("update outside the caller's write scope is refused")
    void updateOutsideScopeIsRefused() {
        grantAtBranches(MemberScopeResolver.PERM_VIEW, MY_BRANCH);
        grantAtBranches(MemberScopeResolver.PERM_MANAGE, MY_BRANCH);
        Member atOtherBranch = member(30L, OTHER_BRANCH);
        given(memberRepository.findByTenantIdAndId(TENANT, 30L)).willReturn(Optional.of(atOtherBranch));
        given(customerBranchRepository.findByTenantIdAndCustomerId(eq(TENANT), anyLong()))
                .willReturn(List.of());

        assertThatThrownBy(() -> service.update(30L, validUpdate()))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(memberRepository, never()).save(any());
        verify(customerRepository, never()).save(any());
    }

    @Test
    @DisplayName("an unparseable date is a ngaySinh field error, never a silent null")
    void invalidDateIsFieldErrorNotSilentNull() {
        grantAtBranches(MemberScopeResolver.PERM_MANAGE, MY_BRANCH);
        Member m = member(31L, MY_BRANCH);
        given(memberRepository.findByTenantIdAndId(TENANT, 31L)).willReturn(Optional.of(m));
        given(customerBranchRepository.findByTenantIdAndCustomerId(eq(TENANT), anyLong()))
                .willReturn(List.of());

        HoiVienUpdateRequest req = validUpdate();
        req.setNgaySinh("31/01/1990");

        FieldValidationException ex = catchThrowableOfType(
                () -> service.update(31L, req), FieldValidationException.class);
        assertThat(ex.getErrors()).containsKey("ngaySinh");

        // The old date must still be there: nothing was written.
        assertThat(m.getCustomer().getDateOfBirth()).isEqualTo(LocalDate.of(1995, 3, 14));
        verify(customerRepository, never()).save(any());
    }

    @Test
    @DisplayName("a branch outside the tenant is a locationId field error")
    void branchFromAnotherTenantIsFieldError() {
        grantAtBranches(MemberScopeResolver.PERM_MANAGE, MY_BRANCH);
        Member m = member(32L, MY_BRANCH);
        given(memberRepository.findByTenantIdAndId(TENANT, 32L)).willReturn(Optional.of(m));
        given(customerBranchRepository.findByTenantIdAndCustomerId(eq(TENANT), anyLong()))
                .willReturn(List.of());

        Tenant other = new Tenant();
        other.setId(2L);
        Branch foreign = new Branch();
        foreign.setId(88L);
        foreign.setTenant(other);
        given(branchRepository.findById(88L)).willReturn(Optional.of(foreign));

        HoiVienUpdateRequest req = validUpdate();
        req.setLocationId("88");

        assertThatThrownBy(() -> service.update(32L, req))
                .isInstanceOf(FieldValidationException.class);
        verify(memberRepository, never()).save(any());
    }

    @Test
    @DisplayName("update writes only whitelisted fields and never touches status or code")
    void updateWhitelist() {
        grantAtBranches(MemberScopeResolver.PERM_MANAGE, MY_BRANCH);
        Member m = member(33L, MY_BRANCH);
        String originalCode = m.getMemberCode();
        String originalStatus = m.getStatus();
        given(memberRepository.findByTenantIdAndId(TENANT, 33L)).willReturn(Optional.of(m));
        given(customerBranchRepository.findByTenantIdAndCustomerId(eq(TENANT), anyLong()))
                .willReturn(List.of());
        given(branchRepository.findById(MY_BRANCH)).willReturn(Optional.of(branch(MY_BRANCH, "CLB 7")));
        given(memberRepository.save(any(Member.class))).willAnswer(inv -> inv.getArgument(0));
        given(customerRepository.save(any(Customer.class))).willAnswer(inv -> inv.getArgument(0));

        service.update(33L, validUpdate());

        assertThat(m.getCustomer().getFullName()).isEqualTo("Nguyen Van B");
        assertThat(m.getCustomer().getDateOfBirth()).isEqualTo(LocalDate.of(1990, 1, 31));
        assertThat(m.getStatus()).as("status has its own command").isEqualTo(originalStatus);
        assertThat(m.getMemberCode()).as("member code is not client-writable").isEqualTo(originalCode);
    }

    // ═══════════════════════════════════════════════════════════════════
    // Status command
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("blocking requires a reason")
    void blockingRequiresReason() {
        grantAtBranches(MemberScopeResolver.PERM_MANAGE, MY_BRANCH);
        Member m = member(40L, MY_BRANCH);
        given(memberRepository.findByTenantIdAndId(TENANT, 40L)).willReturn(Optional.of(m));
        given(customerBranchRepository.findByTenantIdAndCustomerId(eq(TENANT), anyLong()))
                .willReturn(List.of());

        HoiVienStatusRequest req = HoiVienStatusRequest.builder().status("bi-khoa").build();

        FieldValidationException ex = catchThrowableOfType(
                () -> service.changeStatus(40L, req), FieldValidationException.class);
        assertThat(ex.getErrors()).containsKey("reason");
        assertThat(m.getStatus()).isEqualTo("active");
    }

    @Test
    @DisplayName("a retired package slug is rejected instead of being written to members.status")
    void retiredSlugIsRejected() {
        grantAtBranches(MemberScopeResolver.PERM_MANAGE, MY_BRANCH);

        /* "tam-khoa" / "het-han" là trạng thái hợp lệ từ V38 nhưng chỉ suy từ gói (SYS-15): đặt tay
           cũng bị từ chối, như slug đã bỏ. */
        for (String retired : List.of("tam-dung", "huy", "tam-khoa", "het-han")) {
            HoiVienStatusRequest req = HoiVienStatusRequest.builder()
                    .status(retired).reason("ly do").build();
            assertThatThrownBy(() -> service.changeStatus(40L, req))
                    .as("slug %s must not reach the database", retired)
                    .isInstanceOf(FieldValidationException.class);
        }
        verify(memberRepository, never()).save(any());
    }

    @Test
    @DisplayName("blocking a member keeps the package history — no cascade over memberships")
    void blockingDoesNotTouchPackages() {
        grantAtBranches(MemberScopeResolver.PERM_MANAGE, MY_BRANCH);
        Member m = member(41L, MY_BRANCH);
        given(memberRepository.findByTenantIdAndId(TENANT, 41L)).willReturn(Optional.of(m));
        given(customerBranchRepository.findByTenantIdAndCustomerId(eq(TENANT), anyLong()))
                .willReturn(List.of());
        given(memberRepository.save(any(Member.class))).willAnswer(inv -> inv.getArgument(0));

        HoiVienStatusRequest req = HoiVienStatusRequest.builder()
                .status("bi-khoa").reason("No phi 3 thang").build();

        HoiVienResponse response = service.changeStatus(41L, req);

        assertThat(response.getTrangThai()).isEqualTo("bi-khoa");
        assertThat(m.getStatus()).isEqualTo("blocked");
        // Only the member row is written; memberships are a separate aggregate with its own
        // lifecycle, so the member's package history survives the block.
        verify(memberRepository).save(m);
        verifyNoMoreInteractions(customerRepository);
    }

    @Test
    @DisplayName("status change is audited with the reason and the previous value")
    void statusChangeIsAudited() {
        grantAtBranches(MemberScopeResolver.PERM_MANAGE, MY_BRANCH);
        Member m = member(42L, MY_BRANCH);
        given(memberRepository.findByTenantIdAndId(TENANT, 42L)).willReturn(Optional.of(m));
        given(customerBranchRepository.findByTenantIdAndCustomerId(eq(TENANT), anyLong()))
                .willReturn(List.of());
        given(memberRepository.save(any(Member.class))).willAnswer(inv -> inv.getArgument(0));

        service.changeStatus(42L, HoiVienStatusRequest.builder()
                .status("luu-tru").reason("Khach chuyen di").build());

        ArgumentCaptor<Object> before = ArgumentCaptor.forClass(Object.class);
        ArgumentCaptor<Object> after = ArgumentCaptor.forClass(Object.class);
        verify(auditService).log(eq("Member"), eq(42L), eq("CHANGE_STATUS"),
                before.capture(), after.capture(), eq(MY_BRANCH));
        assertThat(before.getValue().toString()).contains("active");
        assertThat(after.getValue().toString()).contains("archived").contains("Khach chuyen di");
    }

    @Test
    @DisplayName("a stale expectedUpdatedAt is a 409, and the record is untouched")
    void staleVersionIsRejected() {
        grantAtBranches(MemberScopeResolver.PERM_MANAGE, MY_BRANCH);
        Member m = member(43L, MY_BRANCH);
        given(memberRepository.findByTenantIdAndId(TENANT, 43L)).willReturn(Optional.of(m));
        given(customerBranchRepository.findByTenantIdAndCustomerId(eq(TENANT), anyLong()))
                .willReturn(List.of());

        HoiVienStatusRequest req = HoiVienStatusRequest.builder()
                .status("bi-khoa").reason("ly do")
                .expectedUpdatedAt(NOW.minusHours(1)) // what the client last read
                .build();

        assertThatThrownBy(() -> service.changeStatus(43L, req))
                .isInstanceOf(StaleVersionException.class);
        assertThat(m.getStatus()).isEqualTo("active");
        verify(memberRepository, never()).save(any());
    }

    @Test
    @DisplayName("the response carries updatedAt so the client has a real version to echo back")
    void responseCarriesVersion() {
        grantAtBranches(MemberScopeResolver.PERM_VIEW, MY_BRANCH);
        Member m = member(44L, MY_BRANCH);
        given(memberRepository.findByTenantIdAndId(TENANT, 44L)).willReturn(Optional.of(m));
        given(customerBranchRepository.findByTenantIdAndCustomerId(eq(TENANT), anyLong()))
                .willReturn(List.of());

        assertThat(service.getById(44L).getUpdatedAt()).isEqualTo(NOW);
    }

    // ═══════════════════════════════════════════════════════════════════
    // P01 and reconciliation
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("manual creation is refused while P01 is open, and creates nothing")
    void manualCreateIsRefusedUnderP01() {
        HoiVienCreateRequest req = HoiVienCreateRequest.builder()
                .hoTen("Nguyen Van C").soDienThoai("0900000000")
                .locationId(String.valueOf(MY_BRANCH)).build();

        assertThatThrownBy(() -> service.create(req))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("POLICY_NOT_CONFIGURED");

        // Crucially: no customer is minted as a side effect, which the old code did on every call.
        verify(customerRepository, never()).save(any());
        verify(memberRepository, never()).save(any());
    }

    @Test
    @DisplayName("an out-of-domain stored status is reported as null, never as active")
    void outOfDomainStatusIsNotReportedActive() {
        grantAtBranches(MemberScopeResolver.PERM_VIEW, MY_BRANCH);
        Member m = member(50L, MY_BRANCH);
        m.setStatus("cancelled"); // a package state the pre-BE-03 code tried to write
        given(memberRepository.findByTenantIdAndId(TENANT, 50L)).willReturn(Optional.of(m));
        given(customerBranchRepository.findByTenantIdAndCustomerId(eq(TENANT), anyLong()))
                .willReturn(List.of());

        HoiVienResponse response = service.getById(50L);

        assertThat(response.getTrangThai())
                .as("a package state must not be laundered into a member status")
                .isNull();
    }

    @Test
    @DisplayName("an unknown status filter is a field error, not a passthrough to SQL")
    void unknownStatusFilterIsFieldError() {
        grantAtBranches(MemberScopeResolver.PERM_VIEW, MY_BRANCH);

        assertThatThrownBy(() -> service.list(null, "tam-dung", null, 1, 20))
                .isInstanceOf(FieldValidationException.class);
        verify(memberRepository, never()).search(anyLong(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("a valid status filter is translated to the DB value")
    void statusFilterIsTranslated() {
        grantAtBranches(MemberScopeResolver.PERM_VIEW, MY_BRANCH);
        given(memberRepository.search(anyLong(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .willReturn(new PageImpl<>(List.of(), Pageable.ofSize(20), 0));

        service.list(null, "bi-khoa", null, 1, 20);

        verify(memberRepository).search(eq(TENANT), isNull(), eq("blocked"), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("page/pageSize stay 1-based and bounded")
    void paginationIsBounded() {
        grantAtBranches(MemberScopeResolver.PERM_VIEW, MY_BRANCH);
        Page<Member> empty = new PageImpl<>(List.of(), Pageable.ofSize(20), 0);
        given(memberRepository.search(anyLong(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).willReturn(empty);

        HoiVienPageResponse response = service.list(null, null, null, 0, 100_000);

        assertThat(response.getPage()).isEqualTo(1);
        assertThat(response.getPageSize()).isEqualTo(200);
    }
}
