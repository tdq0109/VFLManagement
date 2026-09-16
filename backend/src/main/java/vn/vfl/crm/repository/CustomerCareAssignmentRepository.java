package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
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
}
