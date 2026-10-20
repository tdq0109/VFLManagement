package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.tien.RefundRequest;

import java.util.List;
import java.util.Optional;

/** V35 — yêu cầu hoàn tiền (PAY-09). Giám sát tạo; c_tien được THÊM phương thức truy vấn. */
public interface RefundRequestRepository extends JpaRepository<RefundRequest, Long> {

    Optional<RefundRequest> findByTenantIdAndId(Long tenantId, Long id);

    Optional<RefundRequest> findByTenantIdAndIdempotencyKey(Long tenantId, String idempotencyKey);

    List<RefundRequest> findByTenantIdAndOrderIdOrderByRequestedAtAsc(Long tenantId, Long orderId);

    List<RefundRequest> findByTenantIdAndMembershipChangeRequestId(Long tenantId, Long membershipChangeRequestId);

    List<RefundRequest> findByTenantIdAndOriginalPaymentId(Long tenantId, Long originalPaymentId);
}
