package vn.vfl.crm.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.vfl.crm.entity.customer.Member;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface MemberRepository extends JpaRepository<Member, Long> {

    @EntityGraph(attributePaths = {"customer", "homeBranch", "tenant"})
    Page<Member> findByTenantId(Long tenantId, Pageable pageable);

    @EntityGraph(attributePaths = {"customer", "homeBranch", "tenant"})
    Optional<Member> findByTenantIdAndId(Long tenantId, Long id);

    @EntityGraph(attributePaths = {"customer", "homeBranch", "tenant"})
    Optional<Member> findByTenantIdAndCustomerId(Long tenantId, Long customerId);

    /**
     * Scope-aware search.
     *
     * <p>A member matches a branch filter through its home branch <em>or</em> through an
     * approved, non-archived {@code customer_branches} relation — the same rule
     * {@code MemberScopeResolver} applies to a single record, so a row can never appear in a
     * list the caller may not open, and the count can never reveal out-of-scope members.
     *
     * <p>{@code branchIds} null means "no branch restriction" and is only ever passed for a
     * tenant-scoped grant. An empty collection is never passed — the caller denies first.
     */
    /*
     * CAST(:search AS String) is load-bearing, not tidying.
     *
     * `:search` is null whenever the caller lists without a search term. Hibernate then sends
     * an untyped null, and PostgreSQL cannot infer the operand type of `'%' || $1 || '%'`:
     * `||` is overloaded for text, bytea and arrays, so it resolves to bytea and the whole
     * statement dies with `function lower(bytea) does not exist`. Every unfiltered list call
     * returned 500. The cast pins the parameter to text so the operator resolves.
     */
    @Query(value = """
            SELECT m FROM Member m
              JOIN m.customer c
              JOIN m.homeBranch b
            WHERE m.tenant.id = :tenantId
              AND (CAST(:search AS String) IS NULL
                   OR LOWER(c.fullName) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%'))
                   OR LOWER(COALESCE(c.phone, '')) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%'))
                   OR LOWER(m.memberCode) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%')))
              AND (:status IS NULL OR m.status = :status)
              AND (:branchIds IS NULL
                   OR b.id IN :branchIds
                   OR EXISTS (SELECT 1 FROM CustomerBranch cb
                              WHERE cb.tenant.id = m.tenant.id
                                AND cb.customer.id = c.id
                                AND cb.archivedAt IS NULL
                                AND cb.branch.id IN :branchIds))
            ORDER BY m.id DESC
            """,
            countQuery = """
            SELECT COUNT(m) FROM Member m
              JOIN m.customer c
              JOIN m.homeBranch b
            WHERE m.tenant.id = :tenantId
              AND (CAST(:search AS String) IS NULL
                   OR LOWER(c.fullName) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%'))
                   OR LOWER(COALESCE(c.phone, '')) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%'))
                   OR LOWER(m.memberCode) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%')))
              AND (:status IS NULL OR m.status = :status)
              AND (:branchIds IS NULL
                   OR b.id IN :branchIds
                   OR EXISTS (SELECT 1 FROM CustomerBranch cb
                              WHERE cb.tenant.id = m.tenant.id
                                AND cb.customer.id = c.id
                                AND cb.archivedAt IS NULL
                                AND cb.branch.id IN :branchIds))
            """)
    @EntityGraph(attributePaths = {"customer", "homeBranch", "tenant"})
    Page<Member> search(@Param("tenantId") Long tenantId,
                        @Param("search") String search,
                        @Param("status") String status,
                        @Param("branchIds") Collection<Long> branchIds,
                        Pageable pageable);

    /**
     * Serialize member provisioning per tenant for the rest of the transaction.
     *
     * <p>Guards two races at once: two requests minting the same member code, and two
     * requests creating a member for the same customer. The unique indexes
     * {@code (tenant_id, member_code)} and {@code (tenant_id, customer_id)} remain the real
     * backstop; this lock keeps concurrent callers from hitting them in the first place.
     *
     * <p>Transaction-scoped: released on commit or rollback, so no unlock call is needed.
     */
    @Query(value = "SELECT pg_advisory_xact_lock(:namespace, CAST(:tenantId AS int))",
            nativeQuery = true)
    void lockMemberProvisioning(@Param("namespace") int namespace, @Param("tenantId") Long tenantId);

    /**
     * Highest numeric suffix currently used by {@code HV-nnnn} codes in this tenant.
     * Must be called while holding {@link #lockMemberProvisioning}.
     */
    @Query(value = """
            SELECT COALESCE(MAX(CAST(SUBSTRING(member_code FROM '[0-9]+$') AS bigint)), 0)
            FROM members
            WHERE tenant_id = :tenantId
              AND member_code ~ '^HV-[0-9]+$'
            """, nativeQuery = true)
    Long findMaxMemberCodeSuffix(@Param("tenantId") Long tenantId);

    boolean existsByTenantIdAndMemberCode(Long tenantId, String memberCode);

    /**
     * Reconciliation: rows whose stored status is outside {@code active/blocked/archived}.
     *
     * <p>Should always be empty — {@code ck_members_1} forbids anything else — but the
     * pre-BE-03 service actively tried to write {@code frozen}/{@code expired}/{@code cancelled},
     * so a database created without that constraint may hold them. BE-03 reports such rows
     * instead of rewriting them; see {@code V3__members_status_reconciliation.sql}.
     */
    @Query("SELECT m FROM Member m WHERE m.tenant.id = :tenantId "
            + "AND m.status NOT IN ('active', 'frozen', 'expired', 'blocked', 'archived')")
    List<Member> findOutOfDomainStatuses(@Param("tenantId") Long tenantId);
}
