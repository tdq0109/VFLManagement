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
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.platform.ServiceType;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.service.crm.lead.LeadFlow;

import java.time.OffsetDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class LeadService {

    private final LeadRepository leadRepository;
    private final LeadStageHistoryRepository stageHistoryRepository;
    private final LeadOwnerHistoryRepository ownerHistoryRepository;
    private final AuditService auditService;
    private final vn.vfl.crm.service.crm.lead.ParqGate parqGate;

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('CRM_WRITE')")
    public LeadResponse createLead(CreateLeadRequest req) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Tenant tenant = new Tenant();
        tenant.setId(tenantId);

        Customer customer = new Customer();
        customer.setId(req.getCustomerId());
        Branch branch = new Branch();
        branch.setId(req.getBranchId());

        Lead lead = Lead.builder()
                .tenant(tenant).customer(customer).branch(branch)
                .stage("new")
                .opportunityType(req.getOpportunityType())
                .needNote(req.getNeedNote())
                .nextFollowUpAt(req.getNextFollowUpAt())
                .build();

        if (req.getSourceMembershipId() != null) {
            Membership sourceMembership = new Membership();
            sourceMembership.setId(req.getSourceMembershipId());
            lead.setSourceMembership(sourceMembership);
        }

        if (req.getSourceId() != null) {
            LeadSource ls = new LeadSource();
            ls.setId(req.getSourceId());
            lead.setSource(ls);
        }
        if (req.getSourceDetailId() != null) {
            SourceDetail sd = new SourceDetail();
            sd.setId(req.getSourceDetailId());
            lead.setSourceDetail(sd);
        }
        if (req.getAssignedSaleId() != null) {
            Employee sale = new Employee();
            sale.setId(req.getAssignedSaleId());
            lead.setAssignedSale(sale);
        }
        if (req.getInterestedServiceId() != null) {
            ServiceType st = new ServiceType();
            st.setId(req.getInterestedServiceId());
            lead.setInterestedService(st);
        }

        lead = leadRepository.save(lead);

        // Record initial stage history
        recordStageHistory(lead, null, "new", "Lead created", tenantId);

        auditService.log("Lead", lead.getId(), "CREATE", null, req, req.getBranchId());
        return toResponse(lead);
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('CRM_WRITE')")
    public LeadResponse changeStage(Long leadId, StageChangeRequest req) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Lead lead = leadRepository.findByTenantIdAndId(tenantId, leadId)
                .orElseThrow(() -> new IllegalArgumentException("Lead not found"));

        String fromStage = lead.getStage();
        String toStage = req.getNewStage();

        // SRS v1.0 CRM-10 / BR-41 — cùng luật với màn Lead (LeadFlow): chỉ tiến, won do hệ thống.
        if ("lost".equals(toStage)) {
            if (!LeadFlow.dangMo(fromStage)) {
                throw new ProblemException(409, "Lead đã đóng.", null, LeadFlow.LOI_CHUYEN);
            }
            if (req.getReason() == null || req.getReason().isBlank()) {
                throw new IllegalArgumentException("Reason required for lost stage");
            }
        } else {
            String loi = LeadFlow.loiChuyenTay(fromStage, toStage);
            if (loi != null) {
                throw new ProblemException(409, LeadFlow.LOI_WON.equals(loi)
                        ? "Won stage is set automatically on payment confirmation"
                        : "Only a later open stage is allowed", null, loi);
            }
            if (LeadFlow.requiresParq(toStage)) parqGate.requireValid(tenantId, lead.getCustomer().getId());
        }

        lead.setStage(toStage);
        if ("lost".equals(toStage)) {
            lead.setLostReason(req.getReason());
            lead.setClosedAt(OffsetDateTime.now());
        } else {
            // CHECK: closed_at IS NOT NULL <=> stage IN ('won','lost') — mở lại lead phải xoá closed_at
            lead.setClosedAt(null);
        }

        lead = leadRepository.save(lead);
        recordStageHistory(lead, fromStage, toStage,
                req.getReason() != null ? req.getReason() : "Stage changed", tenantId);

        auditService.log("Lead", lead.getId(), "STAGE_CHANGE", fromStage, toStage);
        return toResponse(lead);
    }

    /**
     * Called by PaymentService when first confirmed receipt > 0 (CRM07 won trigger).
     */
    @Transactional
    public void markWon(Lead lead, Long orderId, Long paymentId) {
        // CHECK: stage = 'won' yêu cầu won_order_id và won_at khác NULL
        if (orderId == null) {
            throw new IllegalArgumentException("orderId is required to mark lead as won");
        }
        Long tenantId = TenantContext.getCurrentTenantId();
        String fromStage = lead.getStage();
        lead.setStage("won");
        lead.setWonAt(OffsetDateTime.now());

        if (orderId != null) {
            vn.vfl.crm.entity.sales.Order order = new vn.vfl.crm.entity.sales.Order();
            order.setId(orderId);
            lead.setWonOrder(order);
        }
        if (paymentId != null) {
            vn.vfl.crm.entity.sales.Payment payment = new vn.vfl.crm.entity.sales.Payment();
            payment.setId(paymentId);
            lead.setWonPayment(payment);
        }
        lead.setClosedAt(OffsetDateTime.now());

        leadRepository.save(lead);
        recordStageHistory(lead, fromStage, "won",
                "Payment confirmed — auto won", tenantId);
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('CRM_WRITE')")
    public LeadResponse assignOwner(Long leadId, Long employeeId) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Lead lead = leadRepository.findByTenantIdAndId(tenantId, leadId)
                .orElseThrow(() -> new IllegalArgumentException("Lead not found"));

        Employee sale = new Employee();
        sale.setId(employeeId);
        lead.setAssignedSale(sale);
        lead = leadRepository.save(lead);

        // Record owner history
        Tenant tenant = new Tenant();
        tenant.setId(tenantId);
        User changedBy = new User();
        changedBy.setId(TenantContext.getCurrentUserId());

        LeadOwnerHistory history = LeadOwnerHistory.builder()
                .tenant(tenant).lead(lead).employee(sale)
                .assignedBy(changedBy)
                .validFrom(OffsetDateTime.now())
                .reason("Owner assigned")
                .build();
        ownerHistoryRepository.save(history);

        auditService.log("Lead", leadId, "ASSIGN_OWNER", null, employeeId);
        return toResponse(lead);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('CRM_READ')")
    public Page<LeadResponse> list(String stage, Pageable pageable) {
        Long tenantId = TenantContext.getCurrentTenantId();
        if (stage != null && !stage.isBlank()) {
            return leadRepository.findByTenantIdAndStage(tenantId, stage, pageable).map(this::toResponse);
        }
        return leadRepository.findByTenantId(tenantId, pageable).map(this::toResponse);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('CRM_READ')")
    public LeadResponse getById(Long id) {
        return leadRepository.findByTenantIdAndId(TenantContext.getCurrentTenantId(), id)
                .map(this::toResponse)
                .orElseThrow(() -> new IllegalArgumentException("Lead not found"));
    }

    private void recordStageHistory(Lead lead, String from, String to, String reason, Long tenantId) {
        Tenant tenant = new Tenant();
        tenant.setId(tenantId);
        User user = new User();
        user.setId(TenantContext.getCurrentUserId());

        LeadStageHistory h = LeadStageHistory.builder()
                .tenant(tenant).lead(lead)
                .fromStage(from).toStage(to)
                .changedBy(user).reason(reason)
                .idempotencyKey(UUID.randomUUID().toString())
                .build();
        stageHistoryRepository.save(h);
    }

    private LeadResponse toResponse(Lead l) {
        return LeadResponse.builder()
                .id(l.getId())
                .customerId(l.getCustomer().getId())
                .branchId(l.getBranch().getId())
                .stage(l.getStage())
                .opportunityType(l.getOpportunityType())
                .assignedSaleId(l.getAssignedSale() != null ? l.getAssignedSale().getId() : null)
                .sourceId(l.getSource() != null ? l.getSource().getId() : null)
                .sourceDetailId(l.getSourceDetail() != null ? l.getSourceDetail().getId() : null)
                .interestedServiceId(l.getInterestedService() != null ? l.getInterestedService().getId() : null)
                .sourceMembershipId(l.getSourceMembership() != null ? l.getSourceMembership().getId() : null)
                .needNote(l.getNeedNote())
                .lostReason(l.getLostReason())
                .wonOrderId(l.getWonOrder() != null ? l.getWonOrder().getId() : null)
                .wonPaymentId(l.getWonPayment() != null ? l.getWonPayment().getId() : null)
                .wonAt(l.getWonAt()).closedAt(l.getClosedAt())
                .nextFollowUpAt(l.getNextFollowUpAt())
                .createdAt(l.getCreatedAt())
                .updatedAt(l.getUpdatedAt())
                .build();
    }
}
