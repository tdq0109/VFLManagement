package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.product.PlanBenefit;

import java.util.List;

public interface PlanBenefitRepository extends JpaRepository<PlanBenefit, Long> {

    /** Benefits to snapshot onto the membership at grant time. */
    @EntityGraph(attributePaths = {"serviceType"})
    List<PlanBenefit> findByTenantIdAndProductVersionId(Long tenantId, Long productVersionId);
}
