package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.vfl.crm.entity.product.PlanBranchAccess;

import java.util.List;

public interface PlanBranchAccessRepository extends JpaRepository<PlanBranchAccess, Long> {

    /** Branches the plan grants access to, snapshotted onto the membership at grant time. */
    @EntityGraph(attributePaths = {"branch"})
    List<PlanBranchAccess> findByTenantIdAndProductVersionId(Long tenantId, Long productVersionId);

    /**
     * Chỉ ID của các CLB gói cho dùng — {@code ProductReadinessService} cần đúng bấy nhiêu.
     *
     * <p>Không dùng {@code findBy…} rồi map: bộ kiểm chạy cho từng dòng của mỗi lần preview, và
     * nạp cả thực thể {@code Branch} chỉ để lấy khoá là một vòng truy vấn thừa mỗi dòng.
     */
    @Query("select pba.branch.id from PlanBranchAccess pba "
            + "where pba.tenant.id = :tenantId and pba.productVersion.id = :productVersionId")
    List<Long> branchIds(@Param("tenantId") Long tenantId,
                         @Param("productVersionId") Long productVersionId);
}
