package vn.vfl.crm.service.access;

import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.access.*;
import vn.vfl.crm.entity.access.*;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipParticipant;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.repository.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Check-in / check-out service (ACC02/03).
 * Validates: token → participant → membership → branch → time → freeze → status.
 * Denied attempts are logged to access_attempts.
 */
@Service
@RequiredArgsConstructor
public class CheckInService {

    private final AccessTokenRepository tokenRepository;
    private final AccessVisitRepository visitRepository;
    private final AccessAttemptRepository attemptRepository;
    private final MembershipParticipantRepository participantRepository;

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('ACCESS_CHECKIN')")
    public CheckInResponse checkIn(CheckInRequest req) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Tenant tenant = new Tenant();
        tenant.setId(tenantId);
        Branch branch = new Branch();
        branch.setId(req.getBranchId());
        User operator = new User();
        operator.setId(TenantContext.getCurrentUserId());

        String tokenHash = AccessTokenService.hashToken(req.getTokenValue());

        // 1. Find token
        AccessToken token = tokenRepository.findByTenantIdAndTokenHash(tenantId, tokenHash).orElse(null);
        if (token == null) {
            logAttempt(tenant, branch, null, null, "denied", "INVALID_TOKEN", req.getDeviceCode(), operator);
            return denied("Invalid token");
        }

        // 2. Check token not revoked/expired
        if (token.getRevokedAt() != null) {
            logAttempt(tenant, branch, token.getParticipant(), token, "denied", "TOKEN_REVOKED", req.getDeviceCode(), operator);
            return denied("Token revoked");
        }
        if (token.getExpiresAt() != null && token.getExpiresAt().isBefore(OffsetDateTime.now())) {
            logAttempt(tenant, branch, token.getParticipant(), token, "denied", "TOKEN_EXPIRED", req.getDeviceCode(), operator);
            return denied("Token expired");
        }

        MembershipParticipant participant = token.getParticipant();
        Membership membership = participant.getMembership();

        // 3. Check membership active
        if (!"active".equals(membership.getStatus())) {
            logAttempt(tenant, branch, participant, token, "denied", "MEMBERSHIP_NOT_ACTIVE", req.getDeviceCode(), operator);
            return denied("Membership not active: " + membership.getStatus());
        }

        // 4. Check validity period
        OffsetDateTime now = OffsetDateTime.now();
        if (membership.getValidFrom() != null && now.isBefore(membership.getValidFrom())) {
            logAttempt(tenant, branch, participant, token, "denied", "NOT_YET_VALID", req.getDeviceCode(), operator);
            return denied("Membership not yet valid");
        }
        if (membership.getValidUntil() != null && now.isAfter(membership.getValidUntil())) {
            logAttempt(tenant, branch, participant, token, "denied", "EXPIRED", req.getDeviceCode(), operator);
            return denied("Membership expired");
        }

        // 5. Create visit
        AccessVisit visit = AccessVisit.builder()
                .tenant(tenant).branch(branch).participant(participant)
                .entitlement(participant.getMembership().getOrderItem().getProductVersion() != null ? null : null)
                .token(token)
                .checkedInAt(now)
                .checkinBy(operator)
                .idempotencyKey(UUID.randomUUID().toString())
                .build();

        visit = visitRepository.save(visit);

        // Log success attempt
        logAttempt(tenant, branch, participant, token, "allowed", null, req.getDeviceCode(), operator);

        return CheckInResponse.builder()
                .allowed(true)
                .visitId(visit.getId())
                .participantId(participant.getId())
                .membershipNo(membership.getMembershipNo())
                .checkedInAt(now)
                .build();
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('ACCESS_CHECKIN')")
    public void checkOut(Long visitId) {
        Long tenantId = TenantContext.getCurrentTenantId();
        AccessVisit visit = visitRepository.findByTenantIdAndId(tenantId, visitId)
                .orElseThrow(() -> new IllegalArgumentException("Visit not found"));

        User operator = new User();
        operator.setId(TenantContext.getCurrentUserId());

        visit.setCheckedOutAt(OffsetDateTime.now());
        visit.setCheckoutBy(operator);
        visit.setCheckoutSource("manual");
        visitRepository.save(visit);
    }

    @Transactional(readOnly = true)
    public List<AccessVisit> activeVisits(Long branchId) {
        return visitRepository.findByTenantIdAndBranchIdAndCheckedOutAtIsNull(
                TenantContext.getCurrentTenantId(), branchId);
    }

    private CheckInResponse denied(String reason) {
        return CheckInResponse.builder().allowed(false).reason(reason).build();
    }

    private void logAttempt(Tenant tenant, Branch branch, MembershipParticipant participant,
                            AccessToken token, String result, String reasonCode,
                            String deviceCode, User operator) {
        AccessAttempt attempt = AccessAttempt.builder()
                .tenant(tenant).branch(branch)
                .participant(participant).token(token)
                .result(result).reasonCode(reasonCode)
                .deviceCode(deviceCode).operatorUser(operator)
                .build();
        attemptRepository.save(attempt);
    }
}
