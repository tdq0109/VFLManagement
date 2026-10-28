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

    /**
     * Khoá việc cấp số phiếu thu của tenant trong transaction hiện tại.
     *
     * <p>MAX+1 trần thì hai người thu cùng lúc đọc cùng một giá trị và người thứ hai va unique
     * index. Advisory lock tuần tự hoá việc đó và tự nhả khi commit/rollback.
     */
    /* CAST bắt buộc: PostgreSQL có pg_advisory_xact_lock(bigint) và (int, int), KHÔNG có
       (bigint, int). Truyền thẳng tenantId kiểu bigint làm câu lệnh không khớp hàm nào và
       ném "function does not exist" — một lỗi chỉ lộ ra khi chạy thật. */
    @Query(value = "SELECT pg_advisory_xact_lock(CAST(:tenantId AS int), 8801)", nativeQuery = true)
    void lockReceiptNo(@Param("tenantId") Long tenantId);

    @Query("SELECT p.receiptNo FROM Payment p WHERE p.tenant.id = :tenantId")
    List<String> findReceiptNosByTenant(@Param("tenantId") Long tenantId);

    /**
     * Số lớn nhất của dãy {@code RCP-nnnnn} (API thanh toán cũ). Chỉ đọc đúng dãy đó: bản cũ
     * ({@link #findMaxReceiptNoSequence}) cắt ký tự thứ 5 trở đi của MỌI số phiếu rồi ép kiểu, nên một
     * số khác mẫu (dữ liệu nhập tay, số trước V35) làm câu lệnh hỏng và API trả 409 khó hiểu.
     */
    @Query(value = "SELECT MAX(CAST(SUBSTRING(receipt_no FROM 5) AS bigint)) FROM payments "
            + "WHERE tenant_id = :tid AND receipt_no ~ '^RCP-[0-9]+$'", nativeQuery = true)
    Long maxSoRcp(@Param("tid") Long tenantId);

    @Query("SELECT MAX(CAST(SUBSTRING(p.receiptNo, 5) AS int)) FROM Payment p WHERE p.tenant.id = :tid")
    Integer findMaxReceiptNoSequence(@Param("tid") Long tenantId);
}
