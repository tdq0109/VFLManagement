package vn.vfl.crm.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.platform.Branch;

public interface BranchRepository extends JpaRepository<Branch, Long> {
    Page<Branch> findByTenantId(Long tenantId, Pageable pageable);
}
