package vn.vfl.crm.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.platform.AppRole;

public interface AppRoleRepository extends JpaRepository<AppRole, Long> {
    Page<AppRole> findByTenantId(Long tenantId, Pageable pageable);
}
