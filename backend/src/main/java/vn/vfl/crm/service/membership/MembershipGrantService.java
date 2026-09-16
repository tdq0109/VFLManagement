package vn.vfl.crm.service.membership;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.membership.*;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.service.AuditService;

import java.util.List;

/**
 * Membership grant service (MEM02).
 * Creates membership(s) from confirmed order items — idempotent.
 */
@Service
@RequiredArgsConstructor
public class MembershipGrantService {

    private final MembershipRepository membershipRepository;
    private final OrderItemRepository orderItemRepository;
    private final AuditService auditService;

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('MEMBERSHIP_WRITE')")
    public MembershipResponse grant(GrantRequest req) {
        Long tenantId = TenantContext.getCurrentTenantId();

        // Idempotency: check if membership already exists for this orderItem
        List<Membership> existing = membershipRepository.findByOrderItemId(req.getOrderItemId());
        if (!existing.isEmpty()) {
            return toResponse(existing.get(0));
        }

        OrderItem orderItem = orderItemRepository.findById(req.getOrderItemId())
                .orElseThrow(() -> new IllegalArgumentException("Order item not found"));

        ProductVersion pv = orderItem.getProductVersion();
        Tenant tenant = new Tenant();
        tenant.setId(tenantId);

        // Generate membership number
        String membershipNo = String.format("MEM-%06d", System.currentTimeMillis() % 1000000);

        Membership membership = Membership.builder()
                .tenant(tenant)
                .membershipNo(membershipNo)
                .orderItem(orderItem)
                .instanceNo(1)
                .status("pending")
                .maxParticipantsSnapshot(pv.getMaxParticipants())
                .activationPaymentRatioSnapshot(pv.getActivationPaymentRatio())
                .cancelCutoffMinutesSnapshot(pv.getCancelCutoffMinutes())
                .deductLateCancelSnapshot(pv.getDeductLateCancel())
                .deductNoShowSnapshot(pv.getDeductNoShow())
                .maxFreezeCountSnapshot(pv.getMaxFreezeCount())
                .maxFreezeDaysSnapshot(pv.getMaxFreezeDays())
                .build();

        membership = membershipRepository.save(membership);
        auditService.log("Membership", membership.getId(), "GRANT", null, req);
        return toResponse(membership);
    }

    @Transactional(readOnly = true)
    public Page<MembershipResponse> list(Pageable pageable) {
        return membershipRepository.findByTenantId(TenantContext.getCurrentTenantId(), pageable)
                .map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public MembershipResponse getById(Long id) {
        return membershipRepository.findByTenantIdAndId(TenantContext.getCurrentTenantId(), id)
                .map(this::toResponse)
                .orElseThrow(() -> new IllegalArgumentException("Membership not found"));
    }

    private MembershipResponse toResponse(Membership m) {
        return MembershipResponse.builder()
                .id(m.getId()).membershipNo(m.getMembershipNo())
                .orderItemId(m.getOrderItem().getId())
                .productName(m.getOrderItem().getDescriptionSnapshot())
                .status(m.getStatus())
                .activatedAt(m.getActivatedAt())
                .validFrom(m.getValidFrom()).validUntil(m.getValidUntil())
                .maxParticipants(m.getMaxParticipantsSnapshot())
                .activationPaymentRatio(m.getActivationPaymentRatioSnapshot())
                .instanceNo(m.getInstanceNo())
                .notes(m.getNotes()).createdAt(m.getCreatedAt())
                .build();
    }
}
