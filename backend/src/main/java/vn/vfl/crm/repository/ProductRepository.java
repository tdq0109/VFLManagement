package vn.vfl.crm.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.product.Product;

public interface ProductRepository extends JpaRepository<Product, Long> {
    Page<Product> findByTenantId(Long tenantId, Pageable pageable);
}
