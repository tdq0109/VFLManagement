package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.vfl.crm.entity.sales.Payment;
import java.util.List;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, Long> {
    List<Payment> findByOrderId(Long orderId);
    Optional<Payment> findByTenantIdAndId(Long tenantId, Long id);
    Optional<Payment> findByTenantIdAndIdempotencyKey(Long tenantId, String idempotencyKey);

    @Query("SELECT MAX(CAST(SUBSTRING(p.receiptNo, 5) AS int)) FROM Payment p WHERE p.tenant.id = :tid")
    Integer findMaxReceiptNoSequence(@Param("tid") Long tenantId);
}
