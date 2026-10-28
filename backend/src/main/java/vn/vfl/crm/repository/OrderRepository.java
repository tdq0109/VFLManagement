package vn.vfl.crm.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.vfl.crm.entity.sales.Order;
import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order, Long> {
    Page<Order> findByTenantId(Long tenantId, Pageable pageable);
    Page<Order> findByTenantIdAndStatus(Long tenantId, String status, Pageable pageable);
    Optional<Order> findByTenantIdAndId(Long tenantId, Long id);

    /* Tích hợp đợt C: chỉ đếm số theo mẫu ORD-<số>. Bản cũ ép kiểu MỌI order_no nên một số lạ
       (dữ liệu nạp tay, đơn quầy khác mẫu) làm hỏng mọi lệnh tạo đơn của tenant. */
    @Query(value = "SELECT MAX(CAST(SUBSTRING(o.order_no FROM 5) AS integer)) FROM orders o "
            + "WHERE o.tenant_id = :tid AND o.order_no ~ '^ORD-[0-9]+$'", nativeQuery = true)
    Integer findMaxOrderNoSequence(@Param("tid") Long tenantId);

    /** The draft order already raised for a renewal opportunity, if any (BE-10D). */
    Optional<Order> findFirstByTenantIdAndLeadIdAndStatus(Long tenantId, Long leadId, String status);
}
