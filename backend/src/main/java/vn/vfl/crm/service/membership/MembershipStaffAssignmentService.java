package vn.vfl.crm.service.membership;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.membership.StaffAssignmentRequest;
import vn.vfl.crm.dto.membership.StaffAssignmentResponse;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipStaffAssignment;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.*;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Who looks after a package: care sale and trainer (MEM04, BE-12).
 *
 * <h2>Assignment is narrow on purpose</h2>
 * Changing who cares for a package changes {@code membership_staff_assignments} and nothing
 * else. It deliberately does <strong>not</strong> touch:
 * <ul>
 *   <li>the customer's owner ({@code customer_care_assignments}) — a member can be cared for
 *       by one person and have their package handled by another;</li>
 *   <li>the lead's owner or {@code lead_owner_history};</li>
 *   <li>{@code sales_attribution} — who sold it is a past fact and commission follows it;</li>
 *   <li>{@code session_staff} on sessions already taught — the person who ran that class ran
 *       it, whoever holds the package now.</li>
 * </ul>
 * Reassigning a package in order to move commission or rewrite who taught a session would be
 * the wrong tool, so this service has no access to any of those repositories.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class MembershipStaffAssignmentService {

    /** Contract code {@code MEMBERSHIP_ASSIGN}; unseeded (P06). Seeded stand-in. */
    private static final String PERM_ASSIGN = "MEMBER_MANAGE";
    private static final String PERM_READ = "MEMBER_VIEW";

    private static final Set<String> ROLES = Set.of("care_sale", "trainer");

    /**
     * Job-role codes that qualify someone for each assignment role. A trainer must actually be
     * a coach; a care sale must actually be in sales.
     */
    private static final Map<String, Set<String>> QUALIFYING_JOB_ROLES = Map.of(
            "care_sale", Set.of("SALE", "LEADER", "CTV"),
            "trainer", Set.of("COACH", "PT"));

    private final MembershipStaffAssignmentRepository assignmentRepository;
    private final MembershipRepository membershipRepository;
    private final EmployeeRepository employeeRepository;
    private final EmployeeJobRoleRepository employeeJobRoleRepository;
    private final PermissionEvaluator permissionEvaluator;
    private final AuditService auditService;

    // ═══════════════════════════════════════════════════════════════
    // Assign
    // ═══════════════════════════════════════════════════════════════

    @Transactional
    public StaffAssignmentResponse assign(Long membershipId, StaffAssignmentRequest req) {
        TenantUserPrincipal principal = requirePrincipal();
        Long tenantId = principal.getActiveTenantId();

        if (!ROLES.contains(req.getAssignmentRole())) {
            throw new FieldValidationException("assignmentRole",
                    "Vai trò phải là care_sale hoặc trainer");
        }
        if (req.getValidUntil() != null && !req.getValidUntil().isAfter(req.getValidFrom())) {
            // ck_membership_staff_assignments_2.
            throw new FieldValidationException("validUntil",
                    "validUntil phải sau validFrom");
        }

        Membership membership = membershipRepository.findByTenantIdAndId(tenantId, membershipId)
                .orElseThrow(() -> new ResourceNotFoundException("Membership", membershipId));
        Long branchId = sellingBranchId(membership);
        permissionEvaluator.requirePermission(principal, PERM_ASSIGN, branchId);

        Employee employee = employeeRepository.findById(req.getEmployeeId())
                .filter(e -> e.getTenant().getId().equals(tenantId))
                .orElseThrow(() -> new FieldValidationException("employeeId",
                        "Nhân viên không tồn tại trong tenant"));

        assertEmployable(employee, req, branchId, tenantId);

        // Serialize per package so two handovers of the same role cannot both land.
        assignmentRepository.lockMembershipAssignments(0x41535347, membershipId);

        // Close the outgoing holder of this role at the handover instant. The row is kept —
        // who looked after this member before is history worth having.
        Optional<MembershipStaffAssignment> current = assignmentRepository
                .findCurrentForRole(tenantId, membershipId, req.getAssignmentRole(), req.getValidFrom());
        Long replacedEmployeeId = null;
        if (current.isPresent()) {
            MembershipStaffAssignment outgoing = current.get();
            if (outgoing.getEmployee().getId().equals(employee.getId())) {
                throw new StateConflictException("ASSIGNMENT_UNCHANGED",
                        "Nhân viên này đã đang phụ trách vai trò " + req.getAssignmentRole());
            }
            if (!req.getValidFrom().isAfter(outgoing.getValidFrom())) {
                // Closing it at or before its own start would leave a zero/negative window,
                // which ck_membership_staff_assignments_2 rejects.
                throw new StateConflictException("ASSIGNMENT_OVERLAP",
                        "Thời điểm bàn giao phải sau thời điểm bắt đầu của phân công hiện tại ("
                                + outgoing.getValidFrom() + ")");
            }
            replacedEmployeeId = outgoing.getEmployee().getId();
            outgoing.setValidUntil(req.getValidFrom());
            assignmentRepository.save(outgoing);
        }

        Tenant tenant = new Tenant();
        tenant.setId(tenantId);
        MembershipStaffAssignment assignment = assignmentRepository.save(
                MembershipStaffAssignment.builder()
                        .tenant(tenant)
                        .membership(membership)
                        .employee(employee)
                        .assignmentRole(req.getAssignmentRole())
                        .validFrom(req.getValidFrom())
                        .validUntil(req.getValidUntil())
                        .build());

        auditService.log("MembershipStaffAssignment", assignment.getId(), "ASSIGN_STAFF",
                replacedEmployeeId != null ? Map.of("employeeId", String.valueOf(replacedEmployeeId)) : null,
                Map.of("membershipId", String.valueOf(membershipId),
                        "employeeId", String.valueOf(employee.getId()),
                        "assignmentRole", req.getAssignmentRole(),
                        "validFrom", String.valueOf(req.getValidFrom()),
                        "reason", req.getReason()),
                branchId);

        log.debug("Assigned employee {} as {} on membership {}",
                employee.getId(), req.getAssignmentRole(), membershipId);
        return toResponse(assignment, req.getValidFrom());
    }

    /**
     * The person must still work here, in the right job, at the right club.
     *
     * <p>Assigning a terminated employee would leave a package cared for by nobody while
     * looking assigned.
     */
    private void assertEmployable(Employee employee, StaffAssignmentRequest req,
                                  Long branchId, Long tenantId) {
        if ("terminated".equals(employee.getEmploymentStatus())) {
            throw new PolicyViolationException("EMPLOYEE_NOT_EMPLOYED",
                    "Nhân viên đã nghỉ việc, không nhận phân công mới");
        }
        if (employee.getEndDate() != null
                && !employee.getEndDate().isAfter(req.getValidFrom().toLocalDate())) {
            throw new PolicyViolationException("EMPLOYEE_NOT_EMPLOYED",
                    "Nhân viên kết thúc làm việc từ " + employee.getEndDate());
        }

        Set<String> qualifying = QUALIFYING_JOB_ROLES.get(req.getAssignmentRole());
        LocalDate on = req.getValidFrom().toLocalDate();
        boolean qualified = employeeJobRoleRepository
                .findActiveRoles(tenantId, employee.getId(), on).stream()
                .anyMatch(jr -> qualifying.contains(jr.getJobRole().getCode())
                        && jr.getBranch() != null
                        && jr.getBranch().getId().equals(branchId));
        if (!qualified) {
            throw new PolicyViolationException("EMPLOYEE_ROLE_MISMATCH",
                    "Nhân viên không giữ vai trò phù hợp (" + String.join("/", qualifying)
                            + ") tại chi nhánh của gói");
        }
    }

    // ═══════════════════════════════════════════════════════════════
    // Read
    // ═══════════════════════════════════════════════════════════════

    @Transactional(readOnly = true)
    public List<StaffAssignmentResponse> list(Long membershipId) {
        TenantUserPrincipal principal = requirePrincipal();
        Long tenantId = principal.getActiveTenantId();
        Membership membership = membershipRepository.findByTenantIdAndId(tenantId, membershipId)
                .orElseThrow(() -> new ResourceNotFoundException("Membership", membershipId));
        permissionEvaluator.requirePermission(principal, PERM_READ, sellingBranchId(membership));

        OffsetDateTime now = OffsetDateTime.now();
        return assignmentRepository.findByTenantIdAndMembershipId(tenantId, membershipId).stream()
                .map(a -> toResponse(a, now))
                .toList();
    }

    private StaffAssignmentResponse toResponse(MembershipStaffAssignment a, OffsetDateTime at) {
        Employee employee = a.getEmployee();
        boolean current = (a.getValidFrom() == null || !at.isBefore(a.getValidFrom()))
                && (a.getValidUntil() == null || at.isBefore(a.getValidUntil()));
        return StaffAssignmentResponse.builder()
                .id(String.valueOf(a.getId()))
                .membershipId(a.getMembership() != null ? String.valueOf(a.getMembership().getId()) : null)
                .employeeId(employee != null ? String.valueOf(employee.getId()) : null)
                .employeeName(employee != null
                        ? (employee.getDisplayName() != null
                                ? employee.getDisplayName() : employee.getFullName())
                        : null)
                .assignmentRole(a.getAssignmentRole())
                .validFrom(a.getValidFrom())
                .validUntil(a.getValidUntil())
                .current(current)
                .build();
    }

    private static Long sellingBranchId(Membership membership) {
        return Optional.ofNullable(membership.getOrderItem())
                .map(OrderItem::getOrder)
                .map(order -> order.getBranch() != null ? order.getBranch().getId() : null)
                .orElse(null);
    }

    private static TenantUserPrincipal requirePrincipal() {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        if (principal == null) {
            throw new IllegalStateException("No authenticated principal in context");
        }
        return principal;
    }
}
