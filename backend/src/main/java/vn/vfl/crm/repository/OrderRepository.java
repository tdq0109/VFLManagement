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

    @Query("SELECT MAX(CAST(SUBSTRING(o.orderNo, 5) AS int)) FROM Order o WHERE o.tenant.id = :tid")
    Integer findMaxOrderNoSequence(@Param("tid") Long tenantId);

    /** The draft order already raised for a renewal opportunity, if any (BE-10D). */
    Optional<Order> findFirstByTenantIdAndLeadIdAndStatus(Long tenantId, Long leadId, String status);
}
