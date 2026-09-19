package vn.vfl.crm.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.vfl.crm.entity.membership.UsageLedger;

import java.util.List;
import java.util.Optional;

public interface UsageLedgerRepository extends JpaRepository<UsageLedger, Long> {

    List<UsageLedger> findByTenantIdAndEntitlementId(Long tenantId, Long entitlementId);

    /** The ledger is append-only and keyed by (tenant_id, idempotency_key). */
    Optional<UsageLedger> findByTenantIdAndIdempotencyKey(Long tenantId, String idempotencyKey);

    /**
     * Current balance of an entitlement: the sum of every delta ever written.
     *
     * <p>The ledger is append-only, so the balance is always derived, never stored. A
     * correction is a new reversal or adjustment row, which this sum picks up automatically.
     */
    @Query("""
            SELECT COALESCE(SUM(l.deltaUnits), 0) FROM UsageLedger l
            WHERE l.tenant.id = :tenantId AND l.entitlement.id = :entitlementId
            """)
    int balanceForEntitlement(@Param("tenantId") Long tenantId,
                              @Param("entitlementId") Long entitlementId);

    /** Units already consumed (the negative deltas), as a positive number. */
    @Query("""
            SELECT COALESCE(-SUM(l.deltaUnits), 0) FROM UsageLedger l
            WHERE l.tenant.id = :tenantId AND l.entitlement.id = :entitlementId
              AND l.deltaUnits < 0
            """)
    int consumedForEntitlement(@Param("tenantId") Long tenantId,
                               @Param("entitlementId") Long entitlementId);

    /**
     * Ledger history for one package, newest first and paginated — the history of a long-lived
     * package is unbounded, so it is never returned whole.
     *
     * <p>Filtered by tenant AND by the parent membership: scoping only the package row and
     * then reading its children unfiltered would leak another tenant's ledger.
     */
    @EntityGraph(attributePaths = {"entitlement", "createdBy", "createdBy.employee", "reversesEntry"})
    @Query("""
            SELECT l FROM UsageLedger l
            WHERE l.tenant.id = :tenantId
              AND l.entitlement.membership.id = :membershipId
            ORDER BY l.occurredAt DESC, l.id DESC
            """)
    Page<UsageLedger> findHistoryForMembership(@Param("tenantId") Long tenantId,
                                               @Param("membershipId") Long membershipId,
                                               Pageable pageable);

    boolean existsByTenantIdAndReversesEntryId(Long tenantId, Long reversesEntryId);

    /** Serialize usage writes on one entitlement for the rest of the transaction. */
    @Query(value = "SELECT pg_advisory_xact_lock(:namespace, CAST(:entitlementId AS int))",
            nativeQuery = true)
    void lockEntitlementUsage(@Param("namespace") int namespace,
                              @Param("entitlementId") Long entitlementId);
}
