package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.product.PlanBenefit;

import java.util.List;

public interface PlanBenefitRepository extends JpaRepository<PlanBenefit, Long> {

    /** Benefits to snapshot onto the membership at grant time. */
    @EntityGraph(attributePaths = {"serviceType"})
    List<PlanBenefit> findByTenantIdAndProductVersionId(Long tenantId, Long productVersionId);

    /**
     * Đếm quyền lợi đã khai cho một phiên bản — dùng ở {@code ProductReadinessService}.
     *
     * <p>Đếm chứ không nạp: bộ kiểm chạy cho từng dòng của mỗi lần preview, và nó chỉ cần biết
     * "có hay không", không cần nội dung quyền lợi.
     */
    int countByTenantIdAndProductVersionId(Long tenantId, Long productVersionId);
}
