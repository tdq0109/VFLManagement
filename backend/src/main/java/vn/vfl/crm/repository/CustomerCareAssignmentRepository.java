package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import java.util.Set;
import java.time.OffsetDateTime;
import org.springframework.data.repository.query.Param;
import vn.vfl.crm.entity.customer.CustomerCareAssignment;
import java.util.List;
import java.util.Optional;

public interface CustomerCareAssignmentRepository extends JpaRepository<CustomerCareAssignment, Long> {
    List<CustomerCareAssignment> findByTenantIdAndCustomerBranchId(Long tenantId, Long customerBranchId);

    @Query("SELECT a FROM CustomerCareAssignment a WHERE a.tenant.id = :tid " +
           "AND a.customerBranch.id = :cbId AND a.validUntil IS NULL")
    Optional<CustomerCareAssignment> findActiveByCustomerBranchId(
            @Param("tid") Long tenantId, @Param("cbId") Long customerBranchId);

    /**
     * Is this customer currently assigned to this employee, anywhere in the tenant?
     *
     * <p>An assignment hangs off {@code customer_branches}, so it already carries the branch:
     * "assigned to me" needs no separate branch filter, and a staff member assigned at branch B
     * reaches that customer even though their branch grant is elsewhere.
     *
     * <p>{@code validUntil} null means open-ended. The window is half-open
     * {@code [validFrom, validUntil)}, matching every other validity range in this schema.
     */
    @Query("""
            SELECT COUNT(a) > 0 FROM CustomerCareAssignment a
            WHERE a.tenant.id = :tenantId
              AND a.employee.id = :employeeId
              AND a.customerBranch.customer.id = :customerId
              AND a.customerBranch.archivedAt IS NULL
              AND a.validFrom <= :at
              AND (a.validUntil IS NULL OR a.validUntil > :at)
            """)
    boolean isAssignedTo(@Param("tenantId") Long tenantId,
                         @Param("customerId") Long customerId,
                         @Param("employeeId") Long employeeId,
                         @Param("at") OffsetDateTime at);

    /** Customers currently assigned to this employee — the row filter for an assigned-only list. */
    @Query("""
            SELECT DISTINCT a.customerBranch.customer.id FROM CustomerCareAssignment a
            WHERE a.tenant.id = :tenantId
              AND a.employee.id = :employeeId
              AND a.customerBranch.archivedAt IS NULL
              AND a.validFrom <= :at
              AND (a.validUntil IS NULL OR a.validUntil > :at)
            """)
    Set<Long> findAssignedCustomerIds(@Param("tenantId") Long tenantId,
                                      @Param("employeeId") Long employeeId,
                                      @Param("at") OffsetDateTime at);
}
