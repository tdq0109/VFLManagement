package vn.vfl.crm.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.customer.Lead;
import java.util.Optional;

public interface LeadRepository extends JpaRepository<Lead, Long> {
    Page<Lead> findByTenantId(Long tenantId, Pageable pageable);
    Page<Lead> findByTenantIdAndCustomerId(Long tenantId, Long customerId, Pageable pageable);
    Page<Lead> findByTenantIdAndStage(Long tenantId, String stage, Pageable pageable);
    Page<Lead> findByTenantIdAndBranchIdAndAssignedSaleId(Long tenantId, Long branchId, Long saleId, Pageable pageable);
    Optional<Lead> findByTenantIdAndId(Long tenantId, Long id);
}
