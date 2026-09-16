package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.tenant.Tenant;

public interface TenantRepository extends JpaRepository<Tenant, Long> {
    java.util.Optional<Tenant> findByCode(String code);
}
