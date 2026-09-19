package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.Collection;
import vn.vfl.crm.entity.membership.MembershipEntitlement;

import java.util.List;

public interface MembershipEntitlementRepository extends JpaRepository<MembershipEntitlement, Long> {

    List<MembershipEntitlement> findByTenantIdAndMembershipId(Long tenantId, Long membershipId);

    /**
     * Entitlements a participant could draw on right now (BE-11).
     *
     * <p>Narrowed to active packages inside their validity window whose entitlement is either
     * shared (no participant) or bound to this participant. It deliberately does NOT judge
     * branch, freeze or quota — those belong to the shared eligibility evaluator, and
     * duplicating them here would let the two disagree.
     */
    @EntityGraph(attributePaths = {"membership", "membership.orderItem", "membership.orderItem.order",
            "serviceType", "participant"})
    @Query("""
            SELECT e FROM MembershipEntitlement e
              JOIN e.membership m
            WHERE e.tenant.id = :tenantId
              AND e.usageKind IN :usageKinds
              AND m.status = 'active'
              AND (m.validFrom IS NULL OR m.validFrom <= :at)
              AND (m.validUntil IS NULL OR m.validUntil > :at)
              AND (e.participant IS NULL OR e.participant.id = :participantId)
              AND EXISTS (SELECT 1 FROM MembershipParticipant p
                          WHERE p.tenant.id = e.tenant.id
                            AND p.membership.id = m.id
                            AND p.id = :participantId)
            ORDER BY m.validUntil ASC NULLS LAST, e.id ASC
            """)
    java.util.List<MembershipEntitlement> findUsableForParticipant(
            @Param("tenantId") Long tenantId,
            @Param("participantId") Long participantId,
            @Param("usageKinds") Collection<String> usageKinds,
            @Param("at") OffsetDateTime at);
}
