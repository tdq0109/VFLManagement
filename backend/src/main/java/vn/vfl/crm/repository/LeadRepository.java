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

    /**
     * The open renewal opportunity for a package, if one exists (BE-10D).
     *
     * <p>Reusing it is what stops a second opportunity — and a second order — being raised for
     * the same renewal when a form is submitted twice.
     */
    @org.springframework.data.jpa.repository.Query("""
            SELECT l FROM Lead l
            WHERE l.tenant.id = :tenantId
              AND l.opportunityType = 'renewal'
              AND l.sourceMembership.id = :membershipId
              AND l.stage IN :openStages
            ORDER BY l.id DESC
            LIMIT 1
            """)
    Optional<Lead> findOpenRenewalForMembership(
            @org.springframework.data.repository.query.Param("tenantId") Long tenantId,
            @org.springframework.data.repository.query.Param("membershipId") Long membershipId,
            @org.springframework.data.repository.query.Param("openStages") java.util.Collection<String> openStages);
}
