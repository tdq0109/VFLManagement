package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.product.PlanBranchAccess;

import java.util.List;

public interface PlanBranchAccessRepository extends JpaRepository<PlanBranchAccess, Long> {

    /** Branches the plan grants access to, snapshotted onto the membership at grant time. */
    @EntityGraph(attributePaths = {"branch"})
    List<PlanBranchAccess> findByTenantIdAndProductVersionId(Long tenantId, Long productVersionId);
}
