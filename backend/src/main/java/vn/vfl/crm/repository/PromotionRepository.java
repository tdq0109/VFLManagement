package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.product.Promotion;

import java.util.Optional;

public interface PromotionRepository extends JpaRepository<Promotion, Long> {

    Optional<Promotion> findByTenantIdAndId(Long tenantId, Long id);

    Optional<Promotion> findByTenantIdAndCode(Long tenantId, String code);
}
