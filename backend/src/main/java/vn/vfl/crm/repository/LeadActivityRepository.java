package vn.vfl.crm.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.customer.LeadActivity;
import java.util.Optional;

public interface LeadActivityRepository extends JpaRepository<LeadActivity, Long> {
    Page<LeadActivity> findByTenantIdAndCustomerId(Long tenantId, Long customerId, Pageable pageable);
    Page<LeadActivity> findByTenantIdAndLeadId(Long tenantId, Long leadId, Pageable pageable);
    Optional<LeadActivity> findByTenantIdAndId(Long tenantId, Long id);
}
