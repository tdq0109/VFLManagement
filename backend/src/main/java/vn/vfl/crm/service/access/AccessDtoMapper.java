package vn.vfl.crm.service.access;

import org.springframework.stereotype.Component;
import vn.vfl.crm.dto.access.AccessTokenResponse;
import vn.vfl.crm.dto.access.AccessVisitResponse;
import vn.vfl.crm.entity.access.AccessToken;
import vn.vfl.crm.entity.access.AccessVisit;
import vn.vfl.crm.entity.membership.MembershipEntitlement;
import vn.vfl.crm.entity.membership.MembershipParticipant;
import vn.vfl.crm.entity.platform.Branch;

/**
 * Entity → DTO mapping for the access module (BE-02).
 * <p>
 * Must be called from inside an active transaction: OSIV is off, so lazy
 * associations cannot be resolved after the service returns.
 * <p>
 * {@code tokenHash} is credential material and is never mapped.
 */
@Component
public class AccessDtoMapper {

    public AccessTokenResponse toResponse(AccessToken token) {
        if (token == null) {
            return null;
        }
        MembershipParticipant participant = token.getParticipant();
        return AccessTokenResponse.builder()
                .id(id(token.getId()))
                .participantId(participant != null ? id(participant.getId()) : null)
                .tokenType(token.getTokenType())
                .issuedAt(token.getIssuedAt())
                .expiresAt(token.getExpiresAt())
                .build();
    }

    public AccessVisitResponse toResponse(AccessVisit visit) {
        if (visit == null) {
            return null;
        }
        MembershipParticipant participant = visit.getParticipant();
        Branch branch = visit.getBranch();
        MembershipEntitlement entitlement = visit.getEntitlement();
        return AccessVisitResponse.builder()
                .id(id(visit.getId()))
                .participantId(participant != null ? id(participant.getId()) : null)
                .branchId(branch != null ? id(branch.getId()) : null)
                .entitlementId(entitlement != null ? id(entitlement.getId()) : null)
                .checkedInAt(visit.getCheckedInAt())
                .checkedOutAt(visit.getCheckedOutAt())
                .build();
    }

    /** IDs go on the wire as decimal strings (decisions § 3, BigInt safety). */
    private static String id(Long value) {
        return value != null ? String.valueOf(value) : null;
    }
}
