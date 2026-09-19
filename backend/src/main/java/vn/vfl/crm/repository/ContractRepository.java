package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.vfl.crm.entity.sales.Contract;

import java.util.List;

public interface ContractRepository extends JpaRepository<Contract, Long> {

    List<Contract> findByTenantIdAndOrderId(Long tenantId, Long orderId);

    /** Tenant-scoped existence check, e.g. "is there a signed contract for this order". */
    @Query("""
            SELECT COUNT(c) > 0 FROM Contract c
            WHERE c.tenant.id = :tenantId
              AND c.order.id = :orderId
              AND c.status = :status
            """)
    boolean existsByTenantIdAndOrderIdAndStatus(@Param("tenantId") Long tenantId,
                                                @Param("orderId") Long orderId,
                                                @Param("status") String status);
}
