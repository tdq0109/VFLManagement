package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.sales.DiscountApprovalRequest;

import java.util.List;
import java.util.Optional;

/** V35 — yêu cầu duyệt giảm tay (ORD-01). Giám sát tạo; c_donhang được THÊM phương thức truy vấn. */
public interface DiscountApprovalRequestRepository extends JpaRepository<DiscountApprovalRequest, Long> {

    Optional<DiscountApprovalRequest> findByTenantIdAndId(Long tenantId, Long id);

    Optional<DiscountApprovalRequest> findFirstByTenantIdAndOrderIdAndStatus(Long tenantId, Long orderId, String status);

    List<DiscountApprovalRequest> findByTenantIdAndOrderIdOrderByRequestedAtDesc(Long tenantId, Long orderId);
}
