package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.tien.Receipt;

import java.util.List;
import java.util.Optional;

/** V35 — biên nhận (PAY-08). Giám sát tạo; c_tien được THÊM phương thức truy vấn. */
public interface ReceiptRepository extends JpaRepository<Receipt, Long> {

    Optional<Receipt> findByTenantIdAndPaymentId(Long tenantId, Long paymentId);

    Optional<Receipt> findByTenantIdAndId(Long tenantId, Long id);

    List<Receipt> findByTenantIdAndOrderIdOrderByIssuedAtAsc(Long tenantId, Long orderId);
}
