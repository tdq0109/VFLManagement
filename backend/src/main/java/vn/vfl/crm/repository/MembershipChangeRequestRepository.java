package vn.vfl.crm.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import vn.vfl.crm.entity.membership.MembershipChangeRequest;
import java.util.Optional;

/**
 * The DTO mapper reads membership id plus requestedBy/decidedBy display names, so
 * every finder carries the fetch graph: without it each row costs extra selects
 * (OSIV is off, so mapping happens inside the service transaction).
 */
public interface MembershipChangeRequestRepository extends JpaRepository<MembershipChangeRequest, Long> {

    @EntityGraph(attributePaths = {"membership", "requestedBy", "requestedBy.employee",
            "decidedBy", "decidedBy.employee"})
    Page<MembershipChangeRequest> findByTenantId(Long tenantId, Pageable pageable);

    @EntityGraph(attributePaths = {"membership", "requestedBy", "requestedBy.employee",
            "decidedBy", "decidedBy.employee"})
    Page<MembershipChangeRequest> findByTenantIdAndStatus(Long tenantId, String status, Pageable pageable);

    @EntityGraph(attributePaths = {"membership", "requestedBy", "requestedBy.employee",
            "decidedBy", "decidedBy.employee"})
    Optional<MembershipChangeRequest> findByTenantIdAndId(Long tenantId, Long id);

    Optional<MembershipChangeRequest> findByTenantIdAndIdempotencyKey(Long tenantId, String key);

    long countByTenantIdAndMembershipIdAndStatusIn(Long tenantId, Long membershipId,
                                                   Collection<String> statuses);

    /**
     * Approval queue, scoped to the branches the caller may act at (BE-09).
     *
     * <p>{@code branchIds} null means an unrestricted tenant-wide grant; it is never called
     * with an empty collection, because a caller with no grant is denied before the query
     * runs. Restricting inside the query means the TOTAL cannot reveal a request at another
     * club either — filtering the page alone would still leak the count.
     */
    @EntityGraph(attributePaths = {"membership", "membership.orderItem", "membership.orderItem.order",
            "requestedBy", "requestedBy.employee", "decidedBy", "decidedBy.employee"})
    @Query(value = """
            SELECT cr FROM MembershipChangeRequest cr
              JOIN cr.membership m
              LEFT JOIN m.orderItem oi
              LEFT JOIN oi.order o
            WHERE cr.tenant.id = :tenantId
              AND (:status IS NULL OR cr.status = :status)
              AND (:membershipId IS NULL OR m.id = :membershipId)
              AND (:branchIds IS NULL OR o.branch.id IN :branchIds)
            ORDER BY cr.requestedAt DESC, cr.id DESC
            """,
            countQuery = """
            SELECT COUNT(cr) FROM MembershipChangeRequest cr
              JOIN cr.membership m
              LEFT JOIN m.orderItem oi
              LEFT JOIN oi.order o
            WHERE cr.tenant.id = :tenantId
              AND (:status IS NULL OR cr.status = :status)
              AND (:membershipId IS NULL OR m.id = :membershipId)
              AND (:branchIds IS NULL OR o.branch.id IN :branchIds)
            """)
    Page<MembershipChangeRequest> findQueue(@Param("tenantId") Long tenantId,
                                            @Param("status") String status,
                                            @Param("membershipId") Long membershipId,
                                            @Param("branchIds") Collection<Long> branchIds,
                                            Pageable pageable);

    /** Serialize submissions for one package so two cannot both open a request. */
    @Query(value = "SELECT pg_advisory_xact_lock(:namespace, CAST(:membershipId AS int))",
            nativeQuery = true)
    void lockMembershipRequests(@Param("namespace") int namespace,
                                @Param("membershipId") Long membershipId);

    /**
     * {@code SELECT ... FOR UPDATE} on the request (BE-10A). Mirrors what
     * {@code crm_assert_request_applicable} does in SQL, so the Java path takes the same lock.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT cr FROM MembershipChangeRequest cr WHERE cr.tenant.id = :tenantId AND cr.id = :id")
    Optional<MembershipChangeRequest> lockByTenantIdAndId(@Param("tenantId") Long tenantId,
                                                          @Param("id") Long id);
}
