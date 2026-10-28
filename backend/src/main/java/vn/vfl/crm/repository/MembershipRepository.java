package vn.vfl.crm.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.vfl.crm.entity.membership.Membership;
import java.util.List;
import java.util.Collection;
import java.util.Set;
import java.util.Optional;

public interface MembershipRepository extends JpaRepository<Membership, Long> {

    /*
     * MembershipDtoMapper reads orderItem.id and orderItem.descriptionSnapshot, so the
     * read paths fetch the order item with the row. OSIV is off: the mapping runs inside
     * the service transaction, and without the graph each page row costs an extra select.
     */

    @EntityGraph(attributePaths = "orderItem")
    Optional<Membership> findByTenantIdAndId(Long tenantId, Long id);

    @EntityGraph(attributePaths = "orderItem")
    Page<Membership> findByTenantId(Long tenantId, Pageable pageable);

    /**
     * Tenant-scoped replacement for {@code findByOrderItemId} (BE-05).
     *
     * <p>Ordered by instance so a replayed grant returns the instances in the same order it
     * created them. {@code (tenant_id, order_item_id, instance_no)} is unique, so this is the
     * durable idempotency record for a grant.
     */
    @EntityGraph(attributePaths = {"orderItem", "tenant"})
    List<Membership> findByTenantIdAndOrderItemIdOrderByInstanceNoAsc(Long tenantId, Long orderItemId);

    /**
     * @deprecated not tenant-filtered — cross-tenant risk registered by BE-00. Replaced by
     *             {@link #findByTenantIdAndOrderItemIdOrderByInstanceNoAsc}; kept only because
     *             removing it is outside BE-05's blast radius if another caller appears.
     */
    @Deprecated
    List<Membership> findByOrderItemId(Long orderItemId);

    /** Serialize grants for one order item, so concurrent calls cannot both create instances. */
    @Query(value = "SELECT pg_advisory_xact_lock(:namespace, CAST(:orderItemId AS int))",
            nativeQuery = true)
    void lockOrderItemGrant(@Param("namespace") int namespace, @Param("orderItemId") Long orderItemId);

    /** Highest numeric suffix used by {@code MEM-nnnnnn} membership numbers in this tenant. */
    @Query(value = """
            SELECT COALESCE(MAX(CAST(SUBSTRING(membership_no FROM '[0-9]+$') AS bigint)), 0)
            FROM memberships
            WHERE tenant_id = :tenantId
              AND membership_no ~ '^MEM-[0-9]+$'
            """, nativeQuery = true)
    Long findMaxMembershipNoSuffix(@Param("tenantId") Long tenantId);

    boolean existsByTenantIdAndMembershipNo(Long tenantId, String membershipNo);

    /**
     * Packages a member can use (BE-07): those sold to their customer, plus those they are a
     * participant of — a family package is used by someone who did not buy it.
     *
     * <p>DISTINCT matters: a shared package with several participants would otherwise appear
     * once per participant and inflate both the list and the count.
     */
    @Query(value = """
            SELECT DISTINCT m FROM Membership m
              LEFT JOIN m.orderItem oi
              LEFT JOIN oi.order o
            WHERE m.tenant.id = :tenantId
              AND (o.customer.id = :customerId
                   OR EXISTS (SELECT 1 FROM MembershipParticipant p
                              WHERE p.tenant.id = m.tenant.id
                                AND p.membership.id = m.id
                                AND p.customer.id = :customerId))
            ORDER BY m.id DESC
            """,
            countQuery = """
            SELECT COUNT(DISTINCT m) FROM Membership m
              LEFT JOIN m.orderItem oi
              LEFT JOIN oi.order o
            WHERE m.tenant.id = :tenantId
              AND (o.customer.id = :customerId
                   OR EXISTS (SELECT 1 FROM MembershipParticipant p
                              WHERE p.tenant.id = m.tenant.id
                                AND p.membership.id = m.id
                                AND p.customer.id = :customerId))
            """)
    @EntityGraph(attributePaths = {"orderItem", "tenant"})
    Page<Membership> findForCustomer(@Param("tenantId") Long tenantId,
                                     @Param("customerId") Long customerId,
                                     Pageable pageable);

    /**
     * Of the given customers, which already hold at least one package?
     *
     * <p>Answers "chưa có gói" for a whole page in one query instead of one per row.
     * "Holds a package" uses the same rule as {@link #findForCustomer}: bought it, or is a
     * participant of one someone else bought.
     */
    @Query("""
            SELECT DISTINCT c.id FROM Customer c
            WHERE c.tenant.id = :tenantId
              AND c.id IN :customerIds
              AND (EXISTS (SELECT 1 FROM Membership m
                             JOIN m.orderItem oi
                             JOIN oi.order o
                           WHERE m.tenant.id = c.tenant.id
                             AND o.customer.id = c.id)
                   OR EXISTS (SELECT 1 FROM MembershipParticipant p
                              WHERE p.tenant.id = c.tenant.id
                                AND p.customer.id = c.id))
            """)
    Set<Long> findCustomerIdsHoldingPackage(@Param("tenantId") Long tenantId,
                                            @Param("customerIds") Collection<Long> customerIds);

    /**
     * Gói đã hẹn ngày và đã tới hạn — đầu vào của {@code MembershipScheduleService}.
     *
     * <p>{@code <=} chứ không {@code <}: hẹn đúng thời điểm này thì đã tới hạn, khớp quy ước
     * nửa mở {@code [validFrom, validUntil)} dùng khắp nơi.
     *
     * <p>Lọc cả {@code status} lẫn mốc hẹn dù {@code ck_memberships_scheduled_at} đã buộc hai
     * thứ đi cùng nhau: ràng buộc DB bảo vệ dữ liệu ghi mới, còn truy vấn này chạy trên dữ
     * liệu có sẵn từ trước khi có ràng buộc.
     */
    @Query("SELECT m FROM Membership m "
            + "WHERE m.tenant.id = :tenantId "
            + "  AND m.status = 'scheduled' "
            + "  AND m.scheduledActivationAt IS NOT NULL "
            + "  AND m.scheduledActivationAt <= :tai "
            + "ORDER BY m.scheduledActivationAt ASC")
    List<Membership> scheduledDenHan(@Param("tenantId") Long tenantId,
                                     @Param("tai") java.time.OffsetDateTime tai);

    /** {@code SELECT ... FOR UPDATE} on the package, for the apply path (BE-10A). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM Membership m WHERE m.tenant.id = :tenantId AND m.id = :id")
    Optional<Membership> lockByTenantIdAndId(@Param("tenantId") Long tenantId,
                                             @Param("id") Long id);

    /**
     * Active packages with nobody currently holding {@code role} (BE-12).
     *
     * <p>{@code branchIds} null means a tenant-wide grant; it is never empty, because a caller
     * with no grant is denied before the query runs. The restriction lives in the query so the
     * COUNT cannot leak another club's workload either.
     */
    @Query(value = """
            SELECT m FROM Membership m
              LEFT JOIN m.orderItem oi
              LEFT JOIN oi.order o
            WHERE m.tenant.id = :tenantId
              AND m.status = 'active'
              AND (:branchIds IS NULL OR o.branch.id IN :branchIds)
              AND NOT EXISTS (SELECT 1 FROM MembershipStaffAssignment a
                              WHERE a.tenant.id = m.tenant.id
                                AND a.membership.id = m.id
                                AND a.assignmentRole = :role
                                AND a.validFrom <= :at
                                AND (a.validUntil IS NULL OR a.validUntil > :at))
            ORDER BY m.id DESC
            """,
            countQuery = """
            SELECT COUNT(m) FROM Membership m
              LEFT JOIN m.orderItem oi
              LEFT JOIN oi.order o
            WHERE m.tenant.id = :tenantId
              AND m.status = 'active'
              AND (:branchIds IS NULL OR o.branch.id IN :branchIds)
              AND NOT EXISTS (SELECT 1 FROM MembershipStaffAssignment a
                              WHERE a.tenant.id = m.tenant.id
                                AND a.membership.id = m.id
                                AND a.assignmentRole = :role
                                AND a.validFrom <= :at
                                AND (a.validUntil IS NULL OR a.validUntil > :at))
            """)
    @EntityGraph(attributePaths = {"orderItem", "tenant"})
    Page<Membership> findUnassigned(@Param("tenantId") Long tenantId,
                                    @Param("role") String role,
                                    @Param("at") java.time.OffsetDateTime at,
                                    @Param("branchIds") java.util.Collection<Long> branchIds,
                                    Pageable pageable);

    /** Active packages expiring inside a window, scoped the same way (BE-12). */
    @Query(value = """
            SELECT m FROM Membership m
              LEFT JOIN m.orderItem oi
              LEFT JOIN oi.order o
            WHERE m.tenant.id = :tenantId
              AND m.status = 'active'
              AND m.validUntil IS NOT NULL
              AND m.validUntil > :from
              AND m.validUntil <= :to
              AND (:branchIds IS NULL OR o.branch.id IN :branchIds)
            ORDER BY m.validUntil ASC
            """,
            countQuery = """
            SELECT COUNT(m) FROM Membership m
              LEFT JOIN m.orderItem oi
              LEFT JOIN oi.order o
            WHERE m.tenant.id = :tenantId
              AND m.status = 'active'
              AND m.validUntil IS NOT NULL
              AND m.validUntil > :from
              AND m.validUntil <= :to
              AND (:branchIds IS NULL OR o.branch.id IN :branchIds)
            """)
    @EntityGraph(attributePaths = {"orderItem", "tenant"})
    Page<Membership> findExpiringBetween(@Param("tenantId") Long tenantId,
                                         @Param("from") java.time.OffsetDateTime from,
                                         @Param("to") java.time.OffsetDateTime to,
                                         @Param("branchIds") java.util.Collection<Long> branchIds,
                                         Pageable pageable);
}
