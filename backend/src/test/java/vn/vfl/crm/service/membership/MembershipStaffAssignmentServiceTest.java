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
import vn.vfl.crm.dto.membership.StaffAssignmentRequest;
import vn.vfl.crm.dto.membership.StaffAssignmentResponse;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipStaffAssignment;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.platform.EmployeeJobRole;
import vn.vfl.crm.entity.platform.JobRole;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.*;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

/**
 * BE-12: who looks after a package.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MembershipStaffAssignmentServiceTest {

    private static final Long TENANT = 1L;
    private static final Long BRANCH = 7L;
    private static final Long OTHER_BRANCH = 8L;
    private static final Long MEMBERSHIP = 1001L;
    private static final Long COACH = 800L;
    private static final Long OTHER_COACH = 801L;
    private static final OffsetDateTime HANDOVER =
            OffsetDateTime.of(2026, 9, 18, 12, 0, 0, 0, ZoneOffset.ofHours(7));

    @Mock private MembershipStaffAssignmentRepository assignmentRepository;
    @Mock private MembershipRepository membershipRepository;
    @Mock private EmployeeRepository employeeRepository;
    @Mock private EmployeeJobRoleRepository employeeJobRoleRepository;
    @Mock private PermissionEvaluator permissionEvaluator;
    @Mock private AuditService auditService;

    private MembershipStaffAssignmentService service;

    @BeforeEach
    void setUp() {
        service = new MembershipStaffAssignmentService(assignmentRepository, membershipRepository,
                employeeRepository, employeeJobRoleRepository, permissionEvaluator, auditService);

        TenantUserPrincipal principal = new TenantUserPrincipal(77L, "ql@vfl.vn", "x", true,
                List.of(new TenantUserPrincipal.TenantInfo(TENANT, "VFL", "VFL")),
                TENANT, "VFL", Set.of("LEADER"), Set.of(), Map.of(BRANCH, Set.of("LEADER")));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));

        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP))
                .willReturn(Optional.of(membership()));
        given(employeeRepository.findById(COACH)).willReturn(Optional.of(employee(COACH, "active", null)));
        given(employeeJobRoleRepository.findActiveRoles(anyLong(), anyLong(), any()))
                .willReturn(List.of(jobRole("COACH", BRANCH)));
        given(assignmentRepository.findCurrentForRole(anyLong(), anyLong(), anyString(), any()))
                .willReturn(Optional.empty());
        given(assignmentRepository.save(any(MembershipStaffAssignment.class)))
                .willAnswer(i -> {
                    MembershipStaffAssignment a = i.getArgument(0);
                    if (a.getId() == null) {
                        a.setId(6001L);
                    }
                    return a;
                });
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

    private Membership membership() {
        Branch branch = new Branch();
        branch.setId(BRANCH);
        Order order = Order.builder().id(300L).tenant(tenant()).branch(branch).status("confirmed").build();
        OrderItem item = OrderItem.builder().id(500L).tenant(tenant()).order(order).build();
        return Membership.builder().id(MEMBERSHIP).tenant(tenant()).orderItem(item)
                .status("active").build();
    }

    private Employee employee(Long id, String status, LocalDate endDate) {
        Employee e = new Employee();
        e.setId(id);
        e.setTenant(tenant());
        e.setFullName("Nhan vien " + id);
        e.setDisplayName("NV" + id);
        e.setEmploymentStatus(status);
        e.setEndDate(endDate);
        return e;
    }

    private EmployeeJobRole jobRole(String code, Long branchId) {
        JobRole role = new JobRole();
        role.setId(1L);
        role.setCode(code);
        Branch branch = new Branch();
        branch.setId(branchId);
        EmployeeJobRole ejr = new EmployeeJobRole();
        ejr.setId(1L);
        ejr.setTenant(tenant());
        ejr.setJobRole(role);
        ejr.setBranch(branch);
        ejr.setValidFrom(LocalDate.of(2026, 1, 1));
        return ejr;
    }

    private StaffAssignmentRequest request(String role, Long employeeId) {
        return StaffAssignmentRequest.builder()
                .employeeId(employeeId).assignmentRole(role)
                .validFrom(HANDOVER).reason("Ban giao do PT cu nghi viec").build();
    }

    // ═══════════════════════════════════════════════════════════════════
    // Assign
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("assigning a qualified trainer creates the assignment")
    void assignsQualifiedTrainer() {
        StaffAssignmentResponse response = service.assign(MEMBERSHIP, request("trainer", COACH));

        ArgumentCaptor<MembershipStaffAssignment> saved =
                ArgumentCaptor.forClass(MembershipStaffAssignment.class);
        verify(assignmentRepository).save(saved.capture());
        assertThat(saved.getValue().getAssignmentRole()).isEqualTo("trainer");
        assertThat(saved.getValue().getEmployee().getId()).isEqualTo(COACH);
        assertThat(saved.getValue().getValidFrom()).isEqualTo(HANDOVER);
        assertThat(response.getCurrent()).isTrue();
    }

    @Test
    @DisplayName("a handover closes the outgoing assignment and keeps its row")
    void handoverClosesPreviousAndKeepsHistory() {
        MembershipStaffAssignment outgoing = MembershipStaffAssignment.builder()
                .id(6000L).tenant(tenant()).membership(membership())
                .employee(employee(OTHER_COACH, "active", null))
                .assignmentRole("trainer").validFrom(HANDOVER.minusMonths(3)).build();
        given(assignmentRepository.findCurrentForRole(TENANT, MEMBERSHIP, "trainer", HANDOVER))
                .willReturn(Optional.of(outgoing));

        service.assign(MEMBERSHIP, request("trainer", COACH));

        assertThat(outgoing.getValidUntil()).isEqualTo(HANDOVER);
        // The row survives: who looked after this member before is history.
        verify(assignmentRepository, never()).delete(any());
        verify(assignmentRepository, times(2)).save(any(MembershipStaffAssignment.class));
    }

    @Test
    @DisplayName("assignment touches only the assignment table")
    void assignmentDoesNotTouchOwnershipOrAttribution() {
        service.assign(MEMBERSHIP, request("trainer", COACH));

        // This service holds no repository for customer owner, lead owner, sales attribution
        // or session staff — there is nothing it could rewrite. The package itself is not
        // written either.
        verify(membershipRepository, never()).save(any());
        verify(employeeRepository, never()).save(any());
    }

    @Test
    @DisplayName("the handover reason is audited with the outgoing employee")
    void handoverIsAudited() {
        MembershipStaffAssignment outgoing = MembershipStaffAssignment.builder()
                .id(6000L).tenant(tenant()).membership(membership())
                .employee(employee(OTHER_COACH, "active", null))
                .assignmentRole("trainer").validFrom(HANDOVER.minusMonths(3)).build();
        given(assignmentRepository.findCurrentForRole(TENANT, MEMBERSHIP, "trainer", HANDOVER))
                .willReturn(Optional.of(outgoing));

        service.assign(MEMBERSHIP, request("trainer", COACH));

        ArgumentCaptor<Object> before = ArgumentCaptor.forClass(Object.class);
        ArgumentCaptor<Object> after = ArgumentCaptor.forClass(Object.class);
        verify(auditService).log(eq("MembershipStaffAssignment"), anyLong(), eq("ASSIGN_STAFF"),
                before.capture(), after.capture(), eq(BRANCH));
        assertThat(String.valueOf(before.getValue())).contains(String.valueOf(OTHER_COACH));
        assertThat(String.valueOf(after.getValue())).contains("Ban giao do PT cu nghi viec");
    }

    // ═══════════════════════════════════════════════════════════════════
    // Employee validation
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("a terminated employee cannot be assigned")
    void terminatedEmployeeRefused() {
        given(employeeRepository.findById(COACH))
                .willReturn(Optional.of(employee(COACH, "terminated", null)));

        assertThatThrownBy(() -> service.assign(MEMBERSHIP, request("trainer", COACH)))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("EMPLOYEE_NOT_EMPLOYED");
        verify(assignmentRepository, never()).save(any());
    }

    @Test
    @DisplayName("an employee whose last day has passed cannot be assigned")
    void leavingEmployeeRefused() {
        given(employeeRepository.findById(COACH)).willReturn(Optional.of(
                employee(COACH, "active", HANDOVER.toLocalDate().minusDays(1))));

        assertThatThrownBy(() -> service.assign(MEMBERSHIP, request("trainer", COACH)))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("EMPLOYEE_NOT_EMPLOYED");
    }

    @Test
    @DisplayName("a trainer must actually hold a coach role")
    void wrongJobRoleRefused() {
        given(employeeJobRoleRepository.findActiveRoles(anyLong(), anyLong(), any()))
                .willReturn(List.of(jobRole("SALE", BRANCH)));

        assertThatThrownBy(() -> service.assign(MEMBERSHIP, request("trainer", COACH)))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("EMPLOYEE_ROLE_MISMATCH");
    }

    @Test
    @DisplayName("the role must be held at the package's own branch")
    void wrongBranchRefused() {
        given(employeeJobRoleRepository.findActiveRoles(anyLong(), anyLong(), any()))
                .willReturn(List.of(jobRole("COACH", OTHER_BRANCH)));

        assertThatThrownBy(() -> service.assign(MEMBERSHIP, request("trainer", COACH)))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("EMPLOYEE_ROLE_MISMATCH");
        verify(assignmentRepository, never()).save(any());
    }

    @Test
    @DisplayName("a care_sale role accepts a sales job role")
    void careSaleAcceptsSalesRole() {
        given(employeeJobRoleRepository.findActiveRoles(anyLong(), anyLong(), any()))
                .willReturn(List.of(jobRole("SALE", BRANCH)));

        service.assign(MEMBERSHIP, request("care_sale", COACH));

        verify(assignmentRepository).save(any(MembershipStaffAssignment.class));
    }

    @Test
    @DisplayName("an employee from another tenant is a field error")
    void employeeFromAnotherTenantRefused() {
        Tenant other = new Tenant();
        other.setId(2L);
        Employee foreign = employee(COACH, "active", null);
        foreign.setTenant(other);
        given(employeeRepository.findById(COACH)).willReturn(Optional.of(foreign));

        assertThatThrownBy(() -> service.assign(MEMBERSHIP, request("trainer", COACH)))
                .isInstanceOf(FieldValidationException.class);
    }

    // ═══════════════════════════════════════════════════════════════════
    // Overlap and concurrency
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("the package is locked before the current-holder read")
    void lockPrecedesCurrentRead() {
        service.assign(MEMBERSHIP, request("trainer", COACH));

        var order = inOrder(assignmentRepository);
        order.verify(assignmentRepository).lockMembershipAssignments(anyInt(), eq(MEMBERSHIP));
        order.verify(assignmentRepository)
                .findCurrentForRole(TENANT, MEMBERSHIP, "trainer", HANDOVER);
    }

    @Test
    @DisplayName("a handover dated at or before the current start is refused")
    void backdatedHandoverRefused() {
        MembershipStaffAssignment outgoing = MembershipStaffAssignment.builder()
                .id(6000L).tenant(tenant()).membership(membership())
                .employee(employee(OTHER_COACH, "active", null))
                .assignmentRole("trainer").validFrom(HANDOVER).build();
        given(assignmentRepository.findCurrentForRole(TENANT, MEMBERSHIP, "trainer", HANDOVER))
                .willReturn(Optional.of(outgoing));

        // Closing it at its own start would give a zero-length window, which
        // ck_membership_staff_assignments_2 rejects.
        assertThatThrownBy(() -> service.assign(MEMBERSHIP, request("trainer", COACH)))
                .isInstanceOf(StateConflictException.class)
                .extracting(e -> ((StateConflictException) e).getCode())
                .isEqualTo("ASSIGNMENT_OVERLAP");
    }

    @Test
    @DisplayName("re-assigning the same person to the same role is refused")
    void sameEmployeeRefused() {
        MembershipStaffAssignment outgoing = MembershipStaffAssignment.builder()
                .id(6000L).tenant(tenant()).membership(membership())
                .employee(employee(COACH, "active", null))
                .assignmentRole("trainer").validFrom(HANDOVER.minusMonths(1)).build();
        given(assignmentRepository.findCurrentForRole(TENANT, MEMBERSHIP, "trainer", HANDOVER))
                .willReturn(Optional.of(outgoing));

        assertThatThrownBy(() -> service.assign(MEMBERSHIP, request("trainer", COACH)))
                .isInstanceOf(StateConflictException.class)
                .extracting(e -> ((StateConflictException) e).getCode())
                .isEqualTo("ASSIGNMENT_UNCHANGED");
    }

    @Test
    @DisplayName("care_sale and trainer are independent — assigning one does not close the other")
    void rolesAreIndependent() {
        given(employeeJobRoleRepository.findActiveRoles(anyLong(), anyLong(), any()))
                .willReturn(List.of(jobRole("SALE", BRANCH)));

        service.assign(MEMBERSHIP, request("care_sale", COACH));

        // Only the care_sale holder is looked up; the trainer's assignment is untouched.
        verify(assignmentRepository).findCurrentForRole(TENANT, MEMBERSHIP, "care_sale", HANDOVER);
        verify(assignmentRepository, never())
                .findCurrentForRole(TENANT, MEMBERSHIP, "trainer", HANDOVER);
    }

    // ═══════════════════════════════════════════════════════════════════
    // Validation and scope
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("an unknown assignment role is a field error")
    void unknownRoleRefused() {
        assertThatThrownBy(() -> service.assign(MEMBERSHIP, request("manager", COACH)))
                .isInstanceOf(FieldValidationException.class);
    }

    @Test
    @DisplayName("validUntil must be after validFrom")
    void invertedWindowRefused() {
        StaffAssignmentRequest req = request("trainer", COACH);
        req.setValidUntil(HANDOVER.minusDays(1));

        assertThatThrownBy(() -> service.assign(MEMBERSHIP, req))
                .isInstanceOf(FieldValidationException.class);
    }

    @Test
    @DisplayName("assigning needs permission at the package's branch")
    void permissionRequired() {
        org.mockito.BDDMockito.willThrow(new InsufficientScopeException("MEMBER_MANAGE", BRANCH))
                .given(permissionEvaluator).requirePermission(any(), eq("MEMBER_MANAGE"), eq(BRANCH));

        assertThatThrownBy(() -> service.assign(MEMBERSHIP, request("trainer", COACH)))
                .isInstanceOf(InsufficientScopeException.class);
        verify(assignmentRepository, never()).save(any());
    }

    @Test
    @DisplayName("a package from another tenant is not found")
    void otherTenantPackageNotFound() {
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.assign(MEMBERSHIP, request("trainer", COACH)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("history lists past and current assignments, flagging which is in force")
    void listFlagsCurrent() {
        given(assignmentRepository.findByTenantIdAndMembershipId(TENANT, MEMBERSHIP))
                .willReturn(List.of(
                        MembershipStaffAssignment.builder().id(6000L).tenant(tenant())
                                .membership(membership()).employee(employee(OTHER_COACH, "active", null))
                                .assignmentRole("trainer")
                                .validFrom(OffsetDateTime.now().minusMonths(6))
                                .validUntil(OffsetDateTime.now().minusMonths(1)).build(),
                        MembershipStaffAssignment.builder().id(6001L).tenant(tenant())
                                .membership(membership()).employee(employee(COACH, "active", null))
                                .assignmentRole("trainer")
                                .validFrom(OffsetDateTime.now().minusMonths(1)).build()));

        List<StaffAssignmentResponse> list = service.list(MEMBERSHIP);

        assertThat(list).hasSize(2);
        assertThat(list.get(0).getCurrent()).isFalse();
        assertThat(list.get(1).getCurrent()).isTrue();
        assertThat(list.get(1).getEmployeeName()).isEqualTo("NV" + COACH);
    }
}
