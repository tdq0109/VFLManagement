package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.OffsetDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.vfl.crm.entity.membership.MembershipStaffAssignment;

import java.util.List;

public interface MembershipStaffAssignmentRepository
        extends JpaRepository<MembershipStaffAssignment, Long> {

    @EntityGraph(attributePaths = {"employee", "membership"})
    List<MembershipStaffAssignment> findByTenantIdAndMembershipId(Long tenantId, Long membershipId);

    /**
     * Whether this user is currently assigned to the package (BE-07) — the "assigned" scope
     * level. Matches on the employee behind the user, and only while the assignment window is
     * open, so a trainer who handed the client over loses access.
     */
    @Query("""
            SELECT COUNT(a) > 0 FROM MembershipStaffAssignment a
              JOIN a.employee e
              JOIN User u ON u.employee.id = e.id
            WHERE a.tenant.id = :tenantId
              AND a.membership.id = :membershipId
              AND u.id = :userId
              AND a.validFrom <= CURRENT_TIMESTAMP
              AND (a.validUntil IS NULL OR a.validUntil > CURRENT_TIMESTAMP)
            """)
    boolean existsCurrentAssignment(@Param("tenantId") Long tenantId,
                                    @Param("membershipId") Long membershipId,
                                    @Param("userId") Long userId);

    /** The assignment holding a role on a package at a given moment, if any (BE-12). */
    @EntityGraph(attributePaths = {"employee", "membership"})
    @Query("""
            SELECT a FROM MembershipStaffAssignment a
            WHERE a.tenant.id = :tenantId
              AND a.membership.id = :membershipId
              AND a.assignmentRole = :role
              AND a.validFrom <= :at
              AND (a.validUntil IS NULL OR a.validUntil > :at)
            ORDER BY a.validFrom DESC
            LIMIT 1
            """)
    Optional<MembershipStaffAssignment> findCurrentForRole(
            @Param("tenantId") Long tenantId,
            @Param("membershipId") Long membershipId,
            @Param("role") String role,
            @Param("at") OffsetDateTime at);

    /** Serialize handovers on one package for the rest of the transaction. */
    @Query(value = "SELECT pg_advisory_xact_lock(:namespace, CAST(:membershipId AS int))",
            nativeQuery = true)
    void lockMembershipAssignments(@Param("namespace") int namespace,
                                   @Param("membershipId") Long membershipId);
}
