package vn.vfl.crm.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Collection;
import vn.vfl.crm.entity.customer.Customer;

import java.util.List;
import java.util.Optional;

public interface CustomerRepository extends JpaRepository<Customer, Long> {

    Page<Customer> findByTenantIdAndArchivedAtIsNull(Long tenantId, Pageable pageable);

    Optional<Customer> findByTenantIdAndId(Long tenantId, Long id);

    @Query("SELECT c FROM Customer c WHERE c.tenant.id = :tid AND c.phone = :phone AND c.archivedAt IS NULL")
    List<Customer> findByTenantIdAndPhone(@Param("tid") Long tenantId, @Param("phone") String phone);

    // CAST(:q AS String) for the same reason as MemberRepository.search: an untyped null
    // parameter makes PostgreSQL resolve '%' || ? || '%' to bytea, and the query fails with
    // `function lower(bytea) does not exist`.
    @Query("SELECT c FROM Customer c WHERE c.tenant.id = :tid " +
           "AND (LOWER(c.fullName) LIKE LOWER(CONCAT('%',CAST(:q AS String),'%')) " +
           "OR c.phone LIKE CONCAT('%',CAST(:q AS String),'%') " +
           "OR LOWER(c.email) LIKE LOWER(CONCAT('%',CAST(:q AS String),'%')) " +
           "OR c.customerCode LIKE CONCAT('%',CAST(:q AS String),'%')) " +
           "AND c.archivedAt IS NULL")
    Page<Customer> search(@Param("tid") Long tenantId, @Param("q") String query, Pageable pageable);

    @Query("SELECT MAX(CAST(SUBSTRING(c.customerCode, 5) AS int)) FROM Customer c WHERE c.tenant.id = :tid")
    Integer findMaxCustomerCodeSequence(@Param("tid") Long tenantId);

    /**
     * Customers the caller may see, optionally filtered by a search term.
     *
     * <p>Reach is passed in rather than derived here: {@code tenantWide} short-circuits
     * everything, otherwise a customer qualifies by being related to one of
     * {@code branchIds} <em>or</em> by being one of {@code assignedIds}. The two are a union,
     * because an assignment can point at a branch the caller has no grant for.
     *
     * <p>Empty collections must arrive sentinel-padded (see {@code CustomerReach}); {@code IN ()}
     * is not valid SQL.
     *
     * <p>{@code CAST(:q AS String)} is load-bearing, not decoration: with an untyped null
     * PostgreSQL cannot resolve {@code '%' || ? || '%'} and picks bytea, which fails the whole
     * statement with {@code function lower(bytea) does not exist}.
     */
    @Query(value = """
            SELECT c FROM Customer c
            WHERE c.tenant.id = :tenantId
              AND c.archivedAt IS NULL
              AND (:tenantWide = TRUE
                   OR c.id IN :assignedIds
                   OR EXISTS (SELECT 1 FROM CustomerBranch cb
                              WHERE cb.tenant.id = c.tenant.id
                                AND cb.customer.id = c.id
                                AND cb.archivedAt IS NULL
                                AND cb.branch.id IN :branchIds))
              AND (CAST(:q AS String) IS NULL
                   OR LOWER(c.fullName) LIKE LOWER(CONCAT('%', CAST(:q AS String), '%'))
                   OR LOWER(COALESCE(c.phone, '')) LIKE LOWER(CONCAT('%', CAST(:q AS String), '%'))
                   OR LOWER(COALESCE(c.email, '')) LIKE LOWER(CONCAT('%', CAST(:q AS String), '%'))
                   OR LOWER(c.customerCode) LIKE LOWER(CONCAT('%', CAST(:q AS String), '%')))
            ORDER BY c.id DESC
            """,
            countQuery = """
            SELECT COUNT(c) FROM Customer c
            WHERE c.tenant.id = :tenantId
              AND c.archivedAt IS NULL
              AND (:tenantWide = TRUE
                   OR c.id IN :assignedIds
                   OR EXISTS (SELECT 1 FROM CustomerBranch cb
                              WHERE cb.tenant.id = c.tenant.id
                                AND cb.customer.id = c.id
                                AND cb.archivedAt IS NULL
                                AND cb.branch.id IN :branchIds))
              AND (CAST(:q AS String) IS NULL
                   OR LOWER(c.fullName) LIKE LOWER(CONCAT('%', CAST(:q AS String), '%'))
                   OR LOWER(COALESCE(c.phone, '')) LIKE LOWER(CONCAT('%', CAST(:q AS String), '%'))
                   OR LOWER(COALESCE(c.email, '')) LIKE LOWER(CONCAT('%', CAST(:q AS String), '%'))
                   OR LOWER(c.customerCode) LIKE LOWER(CONCAT('%', CAST(:q AS String), '%')))
            """)
    Page<Customer> searchInReach(@Param("tenantId") Long tenantId,
                                 @Param("tenantWide") boolean tenantWide,
                                 @Param("branchIds") Collection<Long> branchIds,
                                 @Param("assignedIds") Collection<Long> assignedIds,
                                 @Param("q") String q,
                                 Pageable pageable);

    /**
     * Minimal duplicate probe for {@code CUSTOMER_LOOKUP}: how many customers in the whole
     * tenant share this phone, regardless of branch.
     *
     * <p>Returns a count, never rows. Knowing that a match exists is enough to stop someone
     * creating the same person twice; reading who they are needs {@code CUSTOMER_READ} at a
     * branch the caller actually reaches.
     */
    @Query("""
            SELECT COUNT(c) FROM Customer c
            WHERE c.tenant.id = :tenantId
              AND c.archivedAt IS NULL
              AND c.phone = :phone
              AND (:excludeId IS NULL OR c.id <> :excludeId)
            """)
    long countSamePhoneInTenant(@Param("tenantId") Long tenantId,
                                @Param("phone") String phone,
                                @Param("excludeId") Long excludeId);
}
