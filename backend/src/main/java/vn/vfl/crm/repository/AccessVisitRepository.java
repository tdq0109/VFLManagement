package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.access.AccessVisit;
import java.util.List;
import java.util.Optional;

public interface AccessVisitRepository extends JpaRepository<AccessVisit, Long> {
    Optional<AccessVisit> findByTenantIdAndId(Long tenantId, Long id);
    List<AccessVisit> findByTenantIdAndBranchIdAndCheckedOutAtIsNull(Long tenantId, Long branchId);
}
