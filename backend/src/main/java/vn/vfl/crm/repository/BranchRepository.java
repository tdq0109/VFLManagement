package vn.vfl.crm.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.platform.Branch;

import java.util.List;

public interface BranchRepository extends JpaRepository<Branch, Long> {
    Page<Branch> findByTenantId(Long tenantId, Pageable pageable);

    /** CLB thuộc tenant này trong số các id gửi lên — xem javadoc AppRoleRepository. */
    List<Branch> findByTenantIdAndIdIn(Long tenantId, List<Long> ids);
}
