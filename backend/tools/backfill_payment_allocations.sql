-- Vá payment_allocations cho các phiếu thu đã ghi TRƯỚC 24/09.
--
-- ════════════════════════════════════════════════════════════════════
-- Vì sao cần
-- ════════════════════════════════════════════════════════════════════
--
-- `MembershipEligibilityService` tính tỷ lệ đã thu của một gói hoàn toàn từ
-- `payment_allocations`. Cho tới 24/09 KHÔNG một dòng mã nào ghi vào bảng đó, nên mọi phiếu
-- thu ghi trước thời điểm ấy đều không đẩy được gói qua ngưỡng kích hoạt: hợp đồng đã thu đủ
-- mà gói vẫn nằm ở "Chờ kích hoạt" với dòng chữ "Đã thu 0/<tổng> (0%, yêu cầu 100%)".
--
-- Mã đã sửa (xem `PhanBoThanhToan`), nhưng phiếu cũ thì không tự sinh allocation.
--
-- ════════════════════════════════════════════════════════════════════
-- Chạy
-- ════════════════════════════════════════════════════════════════════
--
--   psql "<chuỗi kết nối>" -f tools/backfill_payment_allocations.sql
--
-- CHẠY THỬ trước: bỏ comment khối SELECT ở cuối để xem nó sẽ chèn gì, rồi mới chạy thật.
-- Script không sửa và không xoá dòng nào đang có; nó chỉ chèn cho phiếu CHƯA có allocation.

BEGIN;

WITH phieu_thieu AS (
    -- Chỉ phiếu THU chưa từng được phân bổ. Phiếu chi cố ý bỏ qua: truy vấn kích hoạt lọc
    -- direction='receipt', và tác động của hoàn tiền lên ngưỡng là quyết định nghiệp vụ
    -- chưa ai chốt.
    SELECT p.id, p.tenant_id, p.order_id, p.amount
      FROM payments p
     WHERE p.direction = 'receipt'
       AND p.status IN ('pending', 'confirmed')
       AND NOT EXISTS (SELECT 1 FROM payment_allocations a WHERE a.payment_id = p.id)
),
tong_don AS (
    SELECT oi.order_id, sum(oi.gross_amount) AS tong
      FROM order_items oi
     GROUP BY oi.order_id
    HAVING sum(oi.gross_amount) > 0
),
chia AS (
    SELECT f.id            AS payment_id,
           f.tenant_id,
           oi.id           AS order_item_id,
           oi.tax_rate,
           -- Tỷ trọng theo giá trị dòng, làm tròn về đồng.
           round(f.amount * oi.gross_amount / t.tong, 2) AS gross_tho,
           row_number() over (PARTITION BY f.id ORDER BY oi.line_no)              AS thu_tu,
           count(*)        over (PARTITION BY f.id)                               AS so_dong,
           sum(round(f.amount * oi.gross_amount / t.tong, 2))
               over (PARTITION BY f.id)                                           AS tong_tho,
           f.amount        AS so_tien_phieu
      FROM phieu_thieu f
      JOIN tong_don t   ON t.order_id = f.order_id
      JOIN order_items oi ON oi.order_id = f.order_id
),
cuoi AS (
    -- Phần dư làm tròn dồn vào dòng CUỐI, để Σ allocation ≡ số tiền phiếu — cùng quy ước với
    -- PhanBoThanhToan.phanBo() và ContractPricingCalculator.phanBo().
    SELECT payment_id, tenant_id, order_item_id, tax_rate,
           CASE WHEN thu_tu = so_dong
                THEN gross_tho + (so_tien_phieu - tong_tho)
                ELSE gross_tho END AS gross_amount
      FROM chia
)
INSERT INTO payment_allocations
       (tenant_id, payment_id, order_item_id, gross_amount, tax_amount, net_amount,
        allocated_pos_fee, created_at, updated_at)
SELECT c.tenant_id, c.payment_id, c.order_item_id,
       c.gross_amount,
       -- Thuế nằm TRONG gross (quy ước toàn hệ thống): tax = gross × rate / (1 + rate).
       round(c.gross_amount * coalesce(c.tax_rate, 0)
             / (1 + coalesce(c.tax_rate, 0)), 2) AS tax_amount,
       c.gross_amount - round(c.gross_amount * coalesce(c.tax_rate, 0)
                              / (1 + coalesce(c.tax_rate, 0)), 2) AS net_amount,
       0, now(), now()
  FROM cuoi c
 -- ck_payment_allocations_1 đòi gross > 0.
 WHERE c.gross_amount > 0;

COMMIT;

-- ════════════════════════════════════════════════════════════════════
-- Kiểm sau khi chạy
-- ════════════════════════════════════════════════════════════════════

-- Còn phiếu thu nào chưa được phân bổ không? (kỳ vọng: 0)
SELECT count(*) AS phieu_thu_chua_phan_bo
  FROM payments p
 WHERE p.direction = 'receipt'
   AND p.status IN ('pending', 'confirmed')
   AND NOT EXISTS (SELECT 1 FROM payment_allocations a WHERE a.payment_id = p.id);

-- Σ allocation của mỗi phiếu phải bằng đúng số tiền phiếu.
SELECT p.id AS payment_id, p.amount, sum(a.gross_amount) AS tong_phan_bo,
       CASE WHEN sum(a.gross_amount) = p.amount THEN 'KHOP' ELSE 'LECH' END AS ket_qua
  FROM payments p
  JOIN payment_allocations a ON a.payment_id = p.id
 GROUP BY p.id, p.amount
 ORDER BY p.id;
