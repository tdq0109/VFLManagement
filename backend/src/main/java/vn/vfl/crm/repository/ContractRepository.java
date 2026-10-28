package vn.vfl.crm.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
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

    /**
     * Nạp hợp đồng và GIỮ khoá ghi trên dòng đó tới hết transaction.
     *
     * <h2>Vì sao lệnh xác nhận thanh toán phải khoá</h2>
     *
     * Chống lặp của lệnh ấy dựa vào việc đọc {@code workflow_status}: đã {@code completed} thì
     * trả lại kết quả cũ thay vì cấp gói lần hai. Phép đọc đó chỉ đúng khi hai lời gọi KHÔNG
     * chạy song song. Hai lần bấm cách nhau vài trăm mili giây — chuyện thường gặp khi mạng
     * chậm và người dùng bấm lại — cho hai transaction cùng đọc {@code signed}, cùng kết luận
     * "chưa hoàn tất", và cùng đi tiếp. Khoá tự nhiên
     * {@code (tenant, order_item, instance)} của {@code MembershipGrantService} chặn được việc
     * cấp trùng gói, nhưng không chặn phần còn lại: hai lần đặt mốc Won, hai dòng audit, và
     * quan trọng nhất là hai lượt phân bổ tiền nếu sau này có thêm phiếu.
     *
     * <p>{@code PESSIMISTIC_WRITE} biến chuyện đó thành xếp hàng: lời gọi thứ hai chờ, rồi đọc
     * được {@code completed} mà lời gọi thứ nhất vừa ghi, và đi đúng đường replay.
     *
     * <p>Khoá theo HỢP ĐỒNG chứ không theo đơn: hợp đồng là thứ lệnh này sửa, và mọi đường vào
     * ({@code confirm-payment}, {@code COMPLETE} của bảng chuyển trạng thái) đều đi qua đây.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Contract c WHERE c.tenant.id = :tenantId AND c.id = :id")
    Optional<Contract> khoaDeGhi(@Param("tenantId") Long tenantId, @Param("id") Long id);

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
