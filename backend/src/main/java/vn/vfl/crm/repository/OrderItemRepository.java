package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.sales.OrderItem;

import java.util.List;
import java.util.Optional;

public interface OrderItemRepository extends JpaRepository<OrderItem, Long> {

    List<OrderItem> findByOrderId(Long orderId);

    int countByOrderId(Long orderId);

    /**
     * Tenant-scoped load with everything the grant needs to decide: the order (status,
     * branch, payer) and the priced product version. A bare findById would let one tenant
     * grant against another tenant's order item.
     */
    @EntityGraph(attributePaths = {"order", "order.branch", "order.customer",
            "order.lead", "order.lead.sourceMembership",
            "productVersion", "productVersion.product", "tenant"})
    Optional<OrderItem> findByTenantIdAndId(Long tenantId, Long id);
}
