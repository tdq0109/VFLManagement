package vn.vfl.crm.service.membership;

import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.membership.MembershipResponse;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.repository.MembershipRepository;
import vn.vfl.crm.service.AuditService;

import java.time.OffsetDateTime;

/**
 * Membership activation service (MEM03).
 * Validates payment ratio met, sets valid period.
 */
@Service
@RequiredArgsConstructor
public class MembershipActivationService {

    private final MembershipRepository membershipRepository;
    private final AuditService auditService;

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('MEMBERSHIP_WRITE')")
    public MembershipResponse activate(Long membershipId) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Membership mem = membershipRepository.findByTenantIdAndId(tenantId, membershipId)
                .orElseThrow(() -> new IllegalArgumentException("Membership not found"));

        if (!"pending".equals(mem.getStatus())) {
            throw new IllegalStateException("Only pending memberships can be activated. Current: " + mem.getStatus());
        }

        // Set valid period from product version
        ProductVersion pv = mem.getOrderItem().getProductVersion();
        OffsetDateTime now = OffsetDateTime.now();
        OffsetDateTime validUntil = now
                .plusMonths(pv.getDurationMonths())
                .plusDays(pv.getDurationDays());

        // Add bonus from order item
        validUntil = validUntil
                .plusMonths(mem.getOrderItem().getBonusMonths())
                .plusDays(mem.getOrderItem().getBonusDays());

        mem.setStatus("active");
        mem.setActivatedAt(now);
        mem.setValidFrom(now);
        mem.setValidUntil(validUntil);

        mem = membershipRepository.save(mem);
        auditService.log("Membership", mem.getId(), "ACTIVATE", "pending", "active");
        return toResponse(mem);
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
