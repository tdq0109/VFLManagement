package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.customer.CustomerBranch;

import java.util.List;
import java.util.Optional;

public interface CustomerBranchRepository extends JpaRepository<CustomerBranch, Long> {
    Optional<CustomerBranch> findByTenantIdAndCustomerIdAndBranchId(Long tenantId, Long customerId, Long branchId);
    List<CustomerBranch> findByTenantIdAndCustomerId(Long tenantId, Long customerId);
}
