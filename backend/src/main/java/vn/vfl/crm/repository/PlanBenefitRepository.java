package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.product.PlanBenefit;

public interface PlanBenefitRepository extends JpaRepository<PlanBenefit, Long> {
}
