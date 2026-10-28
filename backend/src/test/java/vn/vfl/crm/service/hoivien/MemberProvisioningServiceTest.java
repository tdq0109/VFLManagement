package vn.vfl.crm.service.hoivien;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.customer.Member;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.ResourceNotFoundException;
import vn.vfl.crm.repository.BranchRepository;
import vn.vfl.crm.repository.CustomerRepository;
import vn.vfl.crm.repository.MemberRepository;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.AuditService;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

/**
 * BE-03: member provisioning for the grant path.
 *
 * <p>Covers the ticket's concurrency cases — one customer ensured twice at the same time, and
 * two different people who happen to share a phone number.
 */
@ExtendWith(MockitoExtension.class)
class MemberProvisioningServiceTest {

    private static final Long TENANT = 1L;
    private static final Long BRANCH = 7L;

    @Mock private MemberRepository memberRepository;
    @Mock private CustomerRepository customerRepository;
    @Mock private BranchRepository branchRepository;
    @Mock private AuditService auditService;

    @InjectMocks private MemberProvisioningService service;

    @BeforeEach
    void authenticate() {
        TenantUserPrincipal principal = new TenantUserPrincipal(
                99L, "sale@vfl.vn", "x", true,
                List.of(new TenantUserPrincipal.TenantInfo(TENANT, "VFL", "VFL")),
                TENANT, "VFL",
                Set.of("LEADER"), Set.of("MEMBER_VIEW", "MEMBER_MANAGE"),
                Map.of(BRANCH, Set.of("LEADER")));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private Customer customer(Long id, String phone) {
        Tenant tenant = new Tenant();
        tenant.setId(TENANT);
        return Customer.builder().id(id).tenant(tenant)
                .customerCode("KH-" + id).fullName("Khach " + id).phone(phone).build();
    }

    private Branch branch() {
        Tenant tenant = new Tenant();
        tenant.setId(TENANT);
        Branch branch = new Branch();
        branch.setId(BRANCH);
        branch.setTenant(tenant);
        branch.setName("VFL Quan 7");
        return branch;
    }

    private Member member(Long id, Customer customer) {
        Tenant tenant = new Tenant();
        tenant.setId(TENANT);
        return Member.builder().id(id).tenant(tenant).customer(customer)
                .memberCode("HV-%04d".formatted(id)).homeBranch(branch()).status("active").build();
    }

    // ── Reuse, never duplicate ──────────────────────────────────────────

    @Test
    @DisplayName("an existing member is reused, not re-created, and no new customer is made")
    void reusesExistingMember() {
        Customer existing = customer(500L, "0912345678");
        Member alreadyThere = member(10L, existing);
        given(customerRepository.findByTenantIdAndId(TENANT, 500L)).willReturn(Optional.of(existing));
        given(memberRepository.findByTenantIdAndCustomerId(TENANT, 500L))
                .willReturn(Optional.of(alreadyThere));

        Member result = service.ensureMemberForCustomer(500L, BRANCH);

        assertThat(result).isSameAs(alreadyThere);
        verify(memberRepository, never()).save(any());
        verify(customerRepository, never()).save(any());
        // Fast path: no lock taken when nothing needs creating.
        verify(memberRepository, never()).lockMemberProvisioning(anyInt(), anyLong());
    }

    @Test
    @DisplayName("a customer without a profile gets one, reusing that same customer record")
    void createsMemberForExistingCustomer() {
        Customer existing = customer(501L, "0912345678");
        given(customerRepository.findByTenantIdAndId(TENANT, 501L)).willReturn(Optional.of(existing));
        given(memberRepository.findByTenantIdAndCustomerId(TENANT, 501L)).willReturn(Optional.empty());
        given(branchRepository.findById(BRANCH)).willReturn(Optional.of(branch()));
        given(memberRepository.findMaxMemberCodeSuffix(TENANT)).willReturn(41L);
        given(memberRepository.existsByTenantIdAndMemberCode(eq(TENANT), anyString())).willReturn(false);
        given(memberRepository.save(any(Member.class))).willAnswer(inv -> {
            Member m = inv.getArgument(0);
            m.setId(11L);
            return m;
        });

        Member result = service.ensureMemberForCustomer(501L, BRANCH);

        assertThat(result.getCustomer()).isSameAs(existing);
        assertThat(result.getMemberCode()).isEqualTo("HV-0042");
        assertThat(result.getStatus()).isEqualTo("active");
        // The customer is selected, never minted by the grant path.
        verify(customerRepository, never()).save(any());
    }

    // ── Concurrency ─────────────────────────────────────────────────────

    @Test
    @DisplayName("concurrent ensure: the lock is taken before the decisive read, and the loser reuses")
    void concurrentEnsureReusesTheWinnersMember() {
        Customer existing = customer(502L, "0912345678");
        Member createdByTheOtherRequest = member(12L, existing);
        given(customerRepository.findByTenantIdAndId(TENANT, 502L)).willReturn(Optional.of(existing));
        // Empty before the lock, present after: exactly what the losing request observes when
        // the winner commits while this one waits on pg_advisory_xact_lock.
        given(memberRepository.findByTenantIdAndCustomerId(TENANT, 502L))
                .willReturn(Optional.empty())
                .willReturn(Optional.of(createdByTheOtherRequest));

        Member result = service.ensureMemberForCustomer(502L, BRANCH);

        assertThat(result).isSameAs(createdByTheOtherRequest);
        verify(memberRepository, never()).save(any());

        InOrder order = inOrder(memberRepository);
        order.verify(memberRepository).findByTenantIdAndCustomerId(TENANT, 502L);
        order.verify(memberRepository).lockMemberProvisioning(anyInt(), eq(TENANT));
        // The re-check must happen after the lock, or the double-check is worthless.
        order.verify(memberRepository).findByTenantIdAndCustomerId(TENANT, 502L);
    }

    @Test
    @DisplayName("member code skips a suffix already taken rather than colliding")
    void memberCodeSkipsCollisions() {
        given(memberRepository.findMaxMemberCodeSuffix(TENANT)).willReturn(41L);
        given(memberRepository.existsByTenantIdAndMemberCode(TENANT, "HV-0042")).willReturn(true);
        given(memberRepository.existsByTenantIdAndMemberCode(TENANT, "HV-0043")).willReturn(false);

        assertThat(service.nextMemberCode(TENANT)).isEqualTo("HV-0043");
    }

    @Test
    @DisplayName("code generation is derived from the code suffix, not from MAX(id)")
    void codeDerivedFromCodeNotId() {
        // MAX(id) is global across tenants; the old implementation used it and produced
        // codes that collided with another tenant's numbering.
        given(memberRepository.findMaxMemberCodeSuffix(TENANT)).willReturn(0L);
        given(memberRepository.existsByTenantIdAndMemberCode(eq(TENANT), anyString())).willReturn(false);

        assertThat(service.nextMemberCode(TENANT)).isEqualTo("HV-0001");
        verify(memberRepository).findMaxMemberCodeSuffix(TENANT);
    }

    // ── Identity ────────────────────────────────────────────────────────

    @Test
    @DisplayName("two people sharing one phone number get separate profiles")
    void sharedPhoneNumberIsNotAnIdentity() {
        // Mother and child on the same phone: two customers, two members. Phone is not unique
        // and is never used as the key — only (tenant_id, customer_id) is.
        Customer mother = customer(600L, "0912345678");
        Customer child = customer(601L, "0912345678");

        given(customerRepository.findByTenantIdAndId(TENANT, 600L)).willReturn(Optional.of(mother));
        given(customerRepository.findByTenantIdAndId(TENANT, 601L)).willReturn(Optional.of(child));
        given(memberRepository.findByTenantIdAndCustomerId(TENANT, 600L)).willReturn(Optional.empty());
        given(memberRepository.findByTenantIdAndCustomerId(TENANT, 601L)).willReturn(Optional.empty());
        given(branchRepository.findById(BRANCH)).willReturn(Optional.of(branch()));
        given(memberRepository.findMaxMemberCodeSuffix(TENANT)).willReturn(1L, 2L);
        given(memberRepository.existsByTenantIdAndMemberCode(eq(TENANT), anyString())).willReturn(false);
        given(memberRepository.save(any(Member.class))).willAnswer(inv -> inv.getArgument(0));

        Member first = service.ensureMemberForCustomer(600L, BRANCH);
        Member second = service.ensureMemberForCustomer(601L, BRANCH);

        assertThat(first.getCustomer().getId()).isEqualTo(600L);
        assertThat(second.getCustomer().getId()).isEqualTo(601L);
        assertThat(first.getMemberCode()).isNotEqualTo(second.getMemberCode());

        ArgumentCaptor<Member> saved = ArgumentCaptor.forClass(Member.class);
        verify(memberRepository, times(2)).save(saved.capture());
        assertThat(saved.getAllValues()).extracting(m -> m.getCustomer().getId())
                .containsExactly(600L, 601L);
    }

    // ── Tenant isolation ────────────────────────────────────────────────

    @Test
    @DisplayName("a customer from another tenant is not found")
    void customerFromAnotherTenantIsNotFound() {
        given(customerRepository.findByTenantIdAndId(TENANT, 999L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.ensureMemberForCustomer(999L, BRANCH))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Customer");
        verify(memberRepository, never()).save(any());
    }

    @Test
    @DisplayName("a branch from another tenant is not accepted as home branch")
    void branchFromAnotherTenantIsRejected() {
        Customer existing = customer(503L, "0912345678");
        Tenant otherTenant = new Tenant();
        otherTenant.setId(2L);
        Branch foreignBranch = new Branch();
        foreignBranch.setId(88L);
        foreignBranch.setTenant(otherTenant);

        given(customerRepository.findByTenantIdAndId(TENANT, 503L)).willReturn(Optional.of(existing));
        given(memberRepository.findByTenantIdAndCustomerId(TENANT, 503L)).willReturn(Optional.empty());
        given(branchRepository.findById(88L)).willReturn(Optional.of(foreignBranch));

        assertThatThrownBy(() -> service.ensureMemberForCustomer(503L, 88L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Branch");
        verify(memberRepository, never()).save(any());
    }
}
