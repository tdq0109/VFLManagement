package vn.vfl.crm.service.membership;

import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.membership.FreezeRequest;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipFreeze;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.repository.MembershipFreezeRepository;
import vn.vfl.crm.repository.MembershipRepository;
import vn.vfl.crm.service.AuditService;

import java.time.Duration;
import java.time.OffsetDateTime;

/**
 * Freeze management (MEM05).
 */
@Service
@RequiredArgsConstructor
public class MembershipFreezeService {

    private final MembershipFreezeRepository freezeRepository;
    private final MembershipRepository membershipRepository;
    private final AuditService auditService;

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('MEMBERSHIP_WRITE')")
    public MembershipFreeze requestFreeze(Long membershipId, FreezeRequest req) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Membership mem = membershipRepository.findByTenantIdAndId(tenantId, membershipId)
                .orElseThrow(() -> new IllegalArgumentException("Membership not found"));

        if (!"active".equals(mem.getStatus())) {
            throw new IllegalStateException("Can only freeze active memberships");
        }

        // Check freeze count limit
        if (mem.getMaxFreezeCountSnapshot() != null) {
            int count = freezeRepository.countActiveFreezes(membershipId);
            if (count >= mem.getMaxFreezeCountSnapshot()) {
                throw new IllegalStateException("Freeze count limit reached: " + mem.getMaxFreezeCountSnapshot());
            }
        }

        // Check freeze days limit
        if (mem.getMaxFreezeDaysSnapshot() != null) {
            long freezeDays = Duration.between(req.getFreezeFrom(), req.getFreezeTo()).toDays();
            if (freezeDays > mem.getMaxFreezeDaysSnapshot()) {
                throw new IllegalStateException("Freeze days exceed limit: " + mem.getMaxFreezeDaysSnapshot());
            }
        }

        Tenant tenant = new Tenant();
        tenant.setId(tenantId);
        User requestedBy = new User();
        requestedBy.setId(TenantContext.getCurrentUserId());

        MembershipFreeze freeze = MembershipFreeze.builder()
                .tenant(tenant).membership(mem)
                .startsAt(req.getFreezeFrom())
                .endsAt(req.getFreezeTo())
                .requestedBy(requestedBy)
                .status("pending")
                .reason(req.getReason() != null ? req.getReason() : "Freeze requested")
                .build();

        freeze = freezeRepository.save(freeze);

        // Extend membership valid_until by freeze duration
        long days = Duration.between(req.getFreezeFrom(), req.getFreezeTo()).toDays();
        if (mem.getValidUntil() != null) {
            mem.setValidUntil(mem.getValidUntil().plusDays(days));
            membershipRepository.save(mem);
        }

        auditService.log("MembershipFreeze", freeze.getId(), "REQUEST_FREEZE", null, req);
        return freeze;
    }
}
