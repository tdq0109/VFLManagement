package vn.vfl.crm.service.membership;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.membership.ChangeRequestDTO;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipChangeRequest;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.repository.MembershipChangeRequestRepository;
import vn.vfl.crm.repository.MembershipRepository;
import vn.vfl.crm.service.AuditService;

import java.time.OffsetDateTime;

/**
 * Change request service (MEM10) — submit/approve/reject membership changes.
 */
@Service
@RequiredArgsConstructor
public class ChangeRequestService {

    private final MembershipChangeRequestRepository changeRequestRepository;
    private final MembershipRepository membershipRepository;
    private final AuditService auditService;

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('MEMBERSHIP_WRITE')")
    public MembershipChangeRequest submit(ChangeRequestDTO req) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Tenant tenant = new Tenant();
        tenant.setId(tenantId);

        Membership membership = membershipRepository.findByTenantIdAndId(tenantId, req.getMembershipId())
                .orElseThrow(() -> new IllegalArgumentException("Membership not found"));

        User requestedBy = new User();
        requestedBy.setId(TenantContext.getCurrentUserId());

        OffsetDateTime now = OffsetDateTime.now();
        MembershipChangeRequest cr = MembershipChangeRequest.builder()
                .tenant(tenant).membership(membership)
                .requestType(req.getRequestType())
                .proposal(req.getProposal() != null ? req.getProposal() : "{}")
                .reason(req.getReason() != null ? req.getReason() : "Change requested")
                .status("requested")
                .requestedBy(requestedBy)
                .effectiveAt(now)
                .expectedMembershipUpdatedAt(now)
                .idempotencyKey(java.util.UUID.randomUUID().toString())
                .build();

        cr = changeRequestRepository.save(cr);
        auditService.log("MembershipChangeRequest", cr.getId(), "SUBMIT", null, req);
        return cr;
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('MEMBERSHIP_APPROVE')")
    public MembershipChangeRequest approve(Long requestId, String reason) {
        Long tenantId = TenantContext.getCurrentTenantId();
        MembershipChangeRequest cr = changeRequestRepository.findByTenantIdAndId(tenantId, requestId)
                .orElseThrow(() -> new IllegalArgumentException("Change request not found"));

        if (!"requested".equals(cr.getStatus())) {
            throw new IllegalStateException("Only requested changes can be approved");
        }

        User reviewedBy = new User();
        reviewedBy.setId(TenantContext.getCurrentUserId());

        cr.setStatus("approved");
        cr.setDecidedBy(reviewedBy);
        cr.setDecidedAt(OffsetDateTime.now());
        cr.setDecisionReason(reason);

        cr = changeRequestRepository.save(cr);
        auditService.log("MembershipChangeRequest", cr.getId(), "APPROVE", "pending", "approved");
        return cr;
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('MEMBERSHIP_APPROVE')")
    public MembershipChangeRequest reject(Long requestId, String reason) {
        Long tenantId = TenantContext.getCurrentTenantId();
        MembershipChangeRequest cr = changeRequestRepository.findByTenantIdAndId(tenantId, requestId)
                .orElseThrow(() -> new IllegalArgumentException("Change request not found"));

        if (!"requested".equals(cr.getStatus())) {
            throw new IllegalStateException("Only requested changes can be rejected");
        }

        User reviewedBy = new User();
        reviewedBy.setId(TenantContext.getCurrentUserId());

        cr.setStatus("rejected");
        cr.setDecidedBy(reviewedBy);
        cr.setDecidedAt(OffsetDateTime.now());
        cr.setDecisionReason(reason);

        cr = changeRequestRepository.save(cr);
        auditService.log("MembershipChangeRequest", cr.getId(), "REJECT", "pending", "rejected");
        return cr;
    }

    @Transactional(readOnly = true)
    public Page<MembershipChangeRequest> list(String status, Pageable pageable) {
        Long tenantId = TenantContext.getCurrentTenantId();
        if (status != null) {
            return changeRequestRepository.findByTenantIdAndStatus(tenantId, status, pageable);
        }
        return changeRequestRepository.findByTenantId(tenantId, pageable);
    }
}
