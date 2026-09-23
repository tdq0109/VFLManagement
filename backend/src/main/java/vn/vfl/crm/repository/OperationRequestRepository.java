package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.sales.OperationRequest;

import java.util.Optional;

public interface OperationRequestRepository extends JpaRepository<OperationRequest, Long> {

    /** Khoá chống lặp là duy nhất TRONG tenant, không phải toàn hệ thống. */
    Optional<OperationRequest> findByTenantIdAndIdempotencyKey(Long tenantId, String idempotencyKey);
}
