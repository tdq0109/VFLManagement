package vn.vfl.crm.service.hr;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.hr.*;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.repository.BranchRepository;
import vn.vfl.crm.repository.EmployeeRepository;
import vn.vfl.crm.service.AuditService;

@Service
@RequiredArgsConstructor
public class EmployeeService {

    private final EmployeeRepository employeeRepository;
    private final BranchRepository branchRepository;
    private final AuditService auditService;

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('STAFF_MANAGE')")
    public EmployeeResponse create(CreateEmployeeRequest req) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Tenant tenant = new Tenant();
        tenant.setId(tenantId);

        Branch branch = branchRepository.findById(req.getHomeBranchId())
                .orElseThrow(() -> new IllegalArgumentException("Branch not found"));

        // Generate employee code (EMP-NNNN)
        Integer maxSeq = employeeRepository.findMaxEmployeeCodeSequence(tenantId);
        int nextSeq = (maxSeq != null ? maxSeq : 0) + 1;
        String empCode = String.format("EMP-%04d", nextSeq);

        Employee emp = Employee.builder()
                .tenant(tenant)
                .homeBranch(branch)
                .employeeCode(empCode)
                .fullName(req.getFullName())
                .displayName(req.getDisplayName())
                .dateOfBirth(req.getDateOfBirth())
                .gender(req.getGender())
                .phone(req.getPhone())
                .email(req.getEmail())
                .address(req.getAddress())
                .hireDate(req.getHireDate())
                .employmentStatus("active")
                .build();

        emp = employeeRepository.save(emp);
        auditService.log("Employee", emp.getId(), "CREATE", null, req, branch.getId());
        return toResponse(emp);
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('STAFF_MANAGE')")
    public EmployeeResponse update(Long id, UpdateEmployeeRequest req) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Employee emp = employeeRepository.findByTenantIdAndId(tenantId, id)
                .orElseThrow(() -> new IllegalArgumentException("Employee not found"));

        EmployeeResponse before = toResponse(emp);

        if (req.getFullName() != null) emp.setFullName(req.getFullName());
        if (req.getDisplayName() != null) emp.setDisplayName(req.getDisplayName());
        if (req.getDateOfBirth() != null) emp.setDateOfBirth(req.getDateOfBirth());
        if (req.getGender() != null) emp.setGender(req.getGender());
        if (req.getPhone() != null) emp.setPhone(req.getPhone());
        if (req.getEmail() != null) emp.setEmail(req.getEmail());
        if (req.getAddress() != null) emp.setAddress(req.getAddress());
        if (req.getEmploymentStatus() != null) emp.setEmploymentStatus(req.getEmploymentStatus());
        if (req.getEndDate() != null) emp.setEndDate(req.getEndDate());

        emp = employeeRepository.save(emp);
        auditService.log("Employee", emp.getId(), "UPDATE", before, toResponse(emp));
        return toResponse(emp);
    }

    @Transactional(readOnly = true)
    public EmployeeResponse getById(Long id) {
        Long tenantId = TenantContext.getCurrentTenantId();
        return employeeRepository.findByTenantIdAndId(tenantId, id)
                .map(this::toResponse)
                .orElseThrow(() -> new IllegalArgumentException("Employee not found"));
    }

    @Transactional(readOnly = true)
    public Page<EmployeeResponse> list(Long branchId, Pageable pageable) {
        Long tenantId = TenantContext.getCurrentTenantId();
        if (branchId != null) {
            return employeeRepository.findByTenantIdAndHomeBranchId(tenantId, branchId, pageable)
                    .map(this::toResponse);
        }
        return employeeRepository.findByTenantId(tenantId, pageable)
                .map(this::toResponse);
    }

    private EmployeeResponse toResponse(Employee e) {
        return EmployeeResponse.builder()
                .id(e.getId()).employeeCode(e.getEmployeeCode())
                .fullName(e.getFullName()).displayName(e.getDisplayName())
                .dateOfBirth(e.getDateOfBirth()).gender(e.getGender())
                .phone(e.getPhone()).email(e.getEmail()).address(e.getAddress())
                .homeBranchId(e.getHomeBranch().getId())
                .homeBranchName(e.getHomeBranch().getName())
                .hireDate(e.getHireDate()).endDate(e.getEndDate())
                .employmentStatus(e.getEmploymentStatus())
                .createdAt(e.getCreatedAt()).build();
    }
}
