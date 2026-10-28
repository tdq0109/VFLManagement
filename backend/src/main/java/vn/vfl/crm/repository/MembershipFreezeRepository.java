package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.vfl.crm.entity.membership.MembershipFreeze;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface MembershipFreezeRepository extends JpaRepository<MembershipFreeze, Long> {

    List<MembershipFreeze> findByMembershipId(Long membershipId);

    /** Tenant-scoped: freezes are read while judging whether a package may be used. */
    @EntityGraph(attributePaths = {"membership", "requestedBy", "requestedBy.employee",
            "approvedBy", "approvedBy.employee"})
    List<MembershipFreeze> findByTenantIdAndMembershipId(Long tenantId, Long membershipId);

    @EntityGraph(attributePaths = {"membership", "membership.orderItem", "membership.orderItem.order",
            "requestedBy", "requestedBy.employee", "approvedBy", "approvedBy.employee"})
    Optional<MembershipFreeze> findByTenantIdAndId(Long tenantId, Long id);

    long countByTenantIdAndMembershipIdAndStatusIn(Long tenantId, Long membershipId,
                                                   Collection<String> statuses);

    /**
     * Freezes of this package whose window overlaps {@code [from, to)} and which still occupy
     * it. Half-open on both sides: a freeze ending exactly when another starts is not an
     * overlap, so back-to-back windows are allowed.
     *
     * <p>A rejected or cancelled freeze occupies nothing, so callers pass only the live
     * statuses.
     */
    @Query("""
            SELECT COUNT(f) FROM MembershipFreeze f
            WHERE f.tenant.id = :tenantId
              AND f.membership.id = :membershipId
              AND f.status IN :statuses
              AND f.startsAt < :to
              AND f.endsAt > :from
            """)
    long countOverlapping(@Param("tenantId") Long tenantId,
                          @Param("membershipId") Long membershipId,
                          @Param("from") OffsetDateTime from,
                          @Param("to") OffsetDateTime to,
                          @Param("statuses") Collection<String> statuses);

    /**
     * Replay lookup by the idempotency marker carried in the reason text.
     * See the BE-08 handoff: {@code membership_freezes} has no key column in the v2 schema.
     */
    @Query("""
            SELECT f FROM MembershipFreeze f
            WHERE f.tenant.id = :tenantId
              AND f.membership.id = :membershipId
              AND f.reason LIKE CONCAT('%', :marker, '%')
            """)
    Optional<MembershipFreeze> findByTenantIdAndMembershipIdAndIdempotencyReason(
            @Param("tenantId") Long tenantId,
            @Param("membershipId") Long membershipId,
            @Param("marker") String marker);

    /** Serialize freeze submissions for one package for the rest of the transaction. */
    @Query(value = "SELECT pg_advisory_xact_lock(:namespace, CAST(:membershipId AS int))",
            nativeQuery = true)
    void lockMembershipFreezes(@Param("namespace") int namespace,
                               @Param("membershipId") Long membershipId);

    @Query("SELECT COUNT(f) FROM MembershipFreeze f WHERE f.membership.id = :mid "
            + "AND f.status IN ('requested', 'approved')")
    int countActiveFreezes(@Param("mid") Long membershipId);
}
