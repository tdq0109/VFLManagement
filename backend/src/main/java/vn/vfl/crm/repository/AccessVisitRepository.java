package vn.vfl.crm.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.vfl.crm.entity.access.AccessVisit;
import java.util.List;
import java.util.Optional;

public interface AccessVisitRepository extends JpaRepository<AccessVisit, Long> {
    Optional<AccessVisit> findByTenantIdAndId(Long tenantId, Long id);
    List<AccessVisit> findByTenantIdAndBranchIdAndCheckedOutAtIsNull(Long tenantId, Long branchId);

    /** Replay lookup: (tenant_id, idempotency_key) is unique on access_visits (BE-11). */
    @EntityGraph(attributePaths = {"participant", "branch", "entitlement", "entitlement.membership"})
    Optional<AccessVisit> findByTenantIdAndIdempotencyKey(Long tenantId, String idempotencyKey);

    /** The participant's visit that has not been closed yet, if any. */
    @EntityGraph(attributePaths = {"participant", "branch", "entitlement", "entitlement.membership"})
    @Query("""
            SELECT v FROM AccessVisit v
            WHERE v.tenant.id = :tenantId
              AND v.participant.id = :participantId
              AND v.checkedOutAt IS NULL
            ORDER BY v.checkedInAt DESC
            LIMIT 1
            """)
    Optional<AccessVisit> findOpenForParticipant(@Param("tenantId") Long tenantId,
                                                 @Param("participantId") Long participantId);

    /** Who is currently inside a club. Paginated. */
    @EntityGraph(attributePaths = {"participant", "branch", "entitlement"})
    @Query("""
            SELECT v FROM AccessVisit v
            WHERE v.tenant.id = :tenantId
              AND v.branch.id = :branchId
              AND v.checkedOutAt IS NULL
            ORDER BY v.checkedInAt DESC
            """)
    Page<AccessVisit> findOpenByBranch(@Param("tenantId") Long tenantId,
                                       @Param("branchId") Long branchId,
                                       Pageable pageable);

    /**
     * Visit history for a member, newest first (BE-11).
     *
     * <p>Joined through the participant's customer to the member profile, so it follows the
     * person rather than one package.
     */
    @EntityGraph(attributePaths = {"participant", "branch", "entitlement"})
    @Query("""
            SELECT v FROM AccessVisit v
              JOIN v.participant p
              JOIN Member m ON m.customer.id = p.customer.id AND m.tenant.id = v.tenant.id
            WHERE v.tenant.id = :tenantId
              AND m.id = :memberId
            ORDER BY v.checkedInAt DESC
            """)
    Page<AccessVisit> findHistoryForMember(@Param("tenantId") Long tenantId,
                                           @Param("memberId") Long memberId,
                                           Pageable pageable);
}
