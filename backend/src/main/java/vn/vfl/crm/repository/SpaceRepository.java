package vn.vfl.crm.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.platform.Space;

public interface SpaceRepository extends JpaRepository<Space, Long> {
    Page<Space> findByTenantIdAndBranchId(Long tenantId, Long branchId, Pageable pageable);
}
