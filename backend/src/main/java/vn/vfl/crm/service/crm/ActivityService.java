package vn.vfl.crm.service.crm;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.crm.*;
import vn.vfl.crm.entity.customer.*;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.repository.LeadActivityRepository;
import vn.vfl.crm.service.AuditService;

import java.time.OffsetDateTime;

@Service
@RequiredArgsConstructor
public class ActivityService {

    private final LeadActivityRepository activityRepository;
    private final AuditService auditService;

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('CRM_WRITE')")
    public ActivityResponse create(Long customerId, CreateActivityRequest req) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Tenant tenant = new Tenant();
        tenant.setId(tenantId);
        Customer customer = new Customer();
        customer.setId(customerId);
        Branch branch = new Branch();
        branch.setId(req.getBranchId());

        LeadActivity activity = LeadActivity.builder()
                .tenant(tenant).customer(customer).branch(branch)
                .activityType(req.getActivityType())
                .notes(req.getDescription())
                .scheduledAt(req.getScheduledAt())
                .status("open")
                .build();

        if (req.getLeadId() != null) {
            Lead lead = new Lead();
            lead.setId(req.getLeadId());
            activity.setLead(lead);
        }
        if (req.getAssignedEmployeeId() != null) {
            Employee emp = new Employee();
            emp.setId(req.getAssignedEmployeeId());
            activity.setAssignedEmployee(emp);
        }

        activity = activityRepository.save(activity);
        auditService.log("LeadActivity", activity.getId(), "CREATE", null, req, req.getBranchId());
        return toResponse(activity);
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('CRM_WRITE')")
    public ActivityResponse complete(Long activityId, String outcome) {
        Long tenantId = TenantContext.getCurrentTenantId();
        LeadActivity activity = activityRepository.findByTenantIdAndId(tenantId, activityId)
                .orElseThrow(() -> new IllegalArgumentException("Activity not found"));
        activity.setStatus("completed");
        activity.setCompletedAt(OffsetDateTime.now());
        activity.setOutcome(outcome);
        activity = activityRepository.save(activity);
        return toResponse(activity);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('CRM_READ')")
    public Page<ActivityResponse> listByCustomer(Long customerId, Pageable pageable) {
        return activityRepository.findByTenantIdAndCustomerId(
                TenantContext.getCurrentTenantId(), customerId, pageable).map(this::toResponse);
    }

    private ActivityResponse toResponse(LeadActivity a) {
        return ActivityResponse.builder()
                .id(a.getId())
                .customerId(a.getCustomer().getId())
                .leadId(a.getLead() != null ? a.getLead().getId() : null)
                .branchId(a.getBranch().getId())
                .activityType(a.getActivityType())
                .description(a.getNotes())
                .status(a.getStatus())
                .assignedEmployeeId(a.getAssignedEmployee() != null ? a.getAssignedEmployee().getId() : null)
                .scheduledAt(a.getScheduledAt())
                .completedAt(a.getCompletedAt())
                .outcome(a.getOutcome())
                .createdAt(a.getCreatedAt())
                .build();
    }
}
