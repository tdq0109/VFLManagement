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
                   OR vfl_fold(COALESCE(o.customer.fullName, '')) LIKE vfl_fold(CONCAT('%', CAST(:q AS String), '%')))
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
                   OR vfl_fold(COALESCE(o.customer.fullName, '')) LIKE vfl_fold(CONCAT('%', CAST(:q AS String), '%')))
            """)
    Page<Contract> search(@Param("tenantId") Long tenantId,
                          @Param("tenantWide") boolean tenantWide,
                          @Param("branchIds") java.util.Collection<Long> branchIds,
                          @Param("workflowStatus") String workflowStatus,
                          @Param("branchId") Long branchId,
                          @Param("q") String q,
                          Pageable pageable);

    /*
     * Danh sách hợp đồng có bộ lọc đầy đủ (04/11/2026) — SQL thuần vì cần giờ địa phương của CLB
     * (`at time zone b.timezone`), thứ JPQL không diễn đạt được.
     *
     * KHÔNG tham số nào được null: chuỗi rỗng / 0 / mốc ngày xa nghĩa là "không lọc". Tham số null
     * không rõ kiểu là nguồn của lỗi `lower(bytea)` cũ; mốc ngày luôn là ngày hợp lệ để
     * `CAST(:tuNgay AS date)` không bao giờ gặp chuỗi rỗng.
     *
     *   :theo        mốc thời gian lọc: lap (ngày lập) | ban (ngày chốt bán) | ky (ngày ký) | kich-hoat
     *   :locThoiGian có lọc ngày/giờ không — hợp đồng chưa có mốc đó (chưa ký…) bị loại khi đang lọc
     *   :tuPhut / :denPhut   khung giờ trong ngày, phút từ 0:00 (0..1439), tính cả hai đầu.
     *                Từ > đến = khung qua nửa đêm (22:00 → 06:00).
     *   :thanhToan   chua-thu | con-no | da-du (so tiền đã xác nhận với tổng dòng đơn)
     */
    String DIEU_KIEN_HOP_DONG = """
              FROM contracts c
              JOIN orders o ON o.tenant_id = c.tenant_id AND o.id = c.order_id
              JOIN branches b ON b.tenant_id = o.tenant_id AND b.id = o.branch_id
              LEFT JOIN customers cu ON cu.tenant_id = o.tenant_id AND cu.id = o.customer_id
              CROSS JOIN LATERAL (
                SELECT (CASE CAST(:theo AS text) WHEN 'ky' THEN c.signed_at WHEN 'kich-hoat' THEN c.completed_at
                                                  WHEN 'ban' THEN o.sold_at ELSE c.created_at END
                        AT TIME ZONE coalesce(b.timezone, 'Asia/Ho_Chi_Minh')) AS luc) mc
              CROSS JOIN LATERAL (
                SELECT coalesce((SELECT sum(oi.gross_amount) FROM order_items oi
                                  WHERE oi.tenant_id = o.tenant_id AND oi.order_id = o.id), 0) AS tong,
                       coalesce((SELECT sum(CASE WHEN x.direction = 'receipt' THEN x.amount ELSE -x.amount END)
                                   FROM payments x WHERE x.tenant_id = o.tenant_id AND x.order_id = o.id
                                    AND x.status = 'confirmed'), 0) AS da_thu) tt
             WHERE c.tenant_id = :tenantId
               AND (:tenantWide OR o.branch_id IN (:branchIds))
               AND (CAST(:workflowStatus AS text) = '' OR c.workflow_status = CAST(:workflowStatus AS text))
               AND (CAST(:branchId AS bigint) = 0 OR o.branch_id = CAST(:branchId AS bigint))
               AND (CAST(:q AS text) = ''
                    OR c.contract_no ILIKE CAST(:qLike AS text)
                    OR vfl_fold(coalesce(cu.full_name, '')) LIKE vfl_fold(CAST(:qLike AS text))
                    OR coalesce(cu.phone, '') ILIKE CAST(:qLike AS text))
               AND (NOT CAST(:locThoiGian AS boolean)
                    OR (mc.luc IS NOT NULL
                        AND mc.luc::date BETWEEN CAST(:tuNgay AS date) AND CAST(:denNgay AS date)
                        AND (CASE WHEN CAST(:tuPhut AS int) <= CAST(:denPhut AS int)
                                  THEN (extract(hour FROM mc.luc) * 60 + extract(minute FROM mc.luc))
                                       BETWEEN CAST(:tuPhut AS int) AND CAST(:denPhut AS int)
                                  ELSE (extract(hour FROM mc.luc) * 60 + extract(minute FROM mc.luc)) >= CAST(:tuPhut AS int)
                                    OR (extract(hour FROM mc.luc) * 60 + extract(minute FROM mc.luc)) <= CAST(:denPhut AS int)
                             END)))
               AND (CAST(:loaiGoi AS text) = ''
                    OR EXISTS (SELECT 1 FROM order_items oi
                                 JOIN product_versions pv ON pv.tenant_id = oi.tenant_id AND pv.id = oi.product_version_id
                                 JOIN products sp ON sp.tenant_id = pv.tenant_id AND sp.id = pv.product_id
                                WHERE oi.tenant_id = o.tenant_id AND oi.order_id = o.id
                                  AND sp.product_type = CAST(:loaiGoi AS text)))
               AND (CAST(:saleId AS bigint) = 0
                    OR EXISTS (SELECT 1 FROM order_items oi
                                 JOIN sales_attributions sa ON sa.tenant_id = oi.tenant_id AND sa.order_item_id = oi.id
                                WHERE oi.tenant_id = o.tenant_id AND oi.order_id = o.id
                                  AND sa.employee_id = CAST(:saleId AS bigint)))
               AND (CAST(:thanhToan AS text) = ''
                    OR (CAST(:thanhToan AS text) = 'chua-thu' AND tt.da_thu <= 0 AND tt.tong > 0)
                    OR (CAST(:thanhToan AS text) = 'con-no' AND tt.da_thu > 0 AND tt.da_thu < tt.tong)
                    OR (CAST(:thanhToan AS text) = 'da-du' AND tt.da_thu >= tt.tong))
            """;

    @Query(value = "SELECT c.* " + DIEU_KIEN_HOP_DONG + " ORDER BY c.created_at DESC, c.id DESC",
            countQuery = "SELECT count(*) " + DIEU_KIEN_HOP_DONG,
            nativeQuery = true)
    Page<Contract> timKiem(@Param("tenantId") long tenantId,
                           @Param("tenantWide") boolean tenantWide,
                           @Param("branchIds") java.util.Collection<Long> branchIds,
                           @Param("workflowStatus") String workflowStatus,
                           @Param("branchId") long branchId,
                           @Param("q") String q,
                           @Param("qLike") String qLike,
                           @Param("theo") String theo,
                           @Param("locThoiGian") boolean locThoiGian,
                           @Param("tuNgay") String tuNgay,
                           @Param("denNgay") String denNgay,
                           @Param("tuPhut") int tuPhut,
                           @Param("denPhut") int denPhut,
                           @Param("loaiGoi") String loaiGoi,
                           @Param("saleId") long saleId,
                           @Param("thanhToan") String thanhToan,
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
