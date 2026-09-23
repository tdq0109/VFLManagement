package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.vfl.crm.entity.sales.Contract;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;

public interface ContractRepository extends JpaRepository<Contract, Long> {

    List<Contract> findByTenantIdAndOrderId(Long tenantId, Long orderId);

    Optional<Contract> findByTenantIdAndId(Long tenantId, Long id);

    /** Chỉ lấy cột số hợp đồng: cấp số không cần tải cả bản ghi. */
    @Query("SELECT c.contractNo FROM Contract c WHERE c.tenant.id = :tenantId")
    List<String> findContractNosByTenant(@Param("tenantId") Long tenantId);

    /**
     * Danh sách hợp đồng trong tầm với, có lọc.
     *
     * <p>{@code branchIds} rỗng phải tới đây đã được thay bằng sentinel: {@code IN ()} không
     * phải SQL hợp lệ. {@code tenantWide} ngắn mạch mọi điều kiện phạm vi.
     *
     * <p>{@code CAST(:q AS String)} là bắt buộc, không phải trang trí: với tham số null không
     * kiểu, PostgreSQL không giải được {@code '%' || ? || '%'} và chọn bytea, làm cả câu lệnh
     * hỏng với {@code function lower(bytea) does not exist}.
     */
    @Query(value = """
            SELECT c FROM Contract c
            JOIN c.order o
            WHERE c.tenant.id = :tenantId
              AND (:tenantWide = TRUE OR o.branch.id IN :branchIds)
              AND (CAST(:workflowStatus AS String) IS NULL OR c.workflowStatus = :workflowStatus)
              AND (:branchId IS NULL OR o.branch.id = :branchId)
              AND (CAST(:q AS String) IS NULL
                   OR LOWER(c.contractNo) LIKE LOWER(CONCAT('%', CAST(:q AS String), '%'))
                   OR LOWER(COALESCE(o.customer.fullName, '')) LIKE LOWER(CONCAT('%', CAST(:q AS String), '%')))
            ORDER BY c.createdAt DESC
            """,
            countQuery = """
            SELECT COUNT(c) FROM Contract c
            JOIN c.order o
            WHERE c.tenant.id = :tenantId
              AND (:tenantWide = TRUE OR o.branch.id IN :branchIds)
              AND (CAST(:workflowStatus AS String) IS NULL OR c.workflowStatus = :workflowStatus)
              AND (:branchId IS NULL OR o.branch.id = :branchId)
              AND (CAST(:q AS String) IS NULL
                   OR LOWER(c.contractNo) LIKE LOWER(CONCAT('%', CAST(:q AS String), '%'))
                   OR LOWER(COALESCE(o.customer.fullName, '')) LIKE LOWER(CONCAT('%', CAST(:q AS String), '%')))
            """)
    Page<Contract> search(@Param("tenantId") Long tenantId,
                          @Param("tenantWide") boolean tenantWide,
                          @Param("branchIds") java.util.Collection<Long> branchIds,
                          @Param("workflowStatus") String workflowStatus,
                          @Param("branchId") Long branchId,
                          @Param("q") String q,
                          Pageable pageable);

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
