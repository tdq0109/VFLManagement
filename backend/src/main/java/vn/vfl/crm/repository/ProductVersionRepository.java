package vn.vfl.crm.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.product.ProductVersion;

public interface ProductVersionRepository extends JpaRepository<ProductVersion, Long> {
    Page<ProductVersion> findByTenantIdAndProductId(Long tenantId, Long productId, Pageable pageable);
    int countByProductId(Long productId);
}
