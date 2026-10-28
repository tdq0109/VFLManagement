package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.sales.OrderItemParticipant;

import java.util.List;

public interface OrderItemParticipantRepository extends JpaRepository<OrderItemParticipant, Long> {
    @EntityGraph(attributePaths = "customer")
    List<OrderItemParticipant> findByTenantIdAndOrderItemIdOrderBySeatNoAsc(Long tenantId, Long orderItemId);

    /** Gỡ người tham gia của mọi dòng một đơn — chỉ khi sửa hợp đồng nháp. */
    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true, clearAutomatically = true)
    @org.springframework.data.jpa.repository.Query("""
            DELETE FROM OrderItemParticipant p
            WHERE p.tenant.id = :tenantId
              AND p.orderItem.id IN (SELECT i.id FROM OrderItem i
                                     WHERE i.tenant.id = :tenantId AND i.order.id = :orderId)
            """)
    int deleteByTenantIdAndOrderId(@org.springframework.data.repository.query.Param("tenantId") Long tenantId,
                                   @org.springframework.data.repository.query.Param("orderId") Long orderId);
}

