-- Năm câu hỏi đối soát, là view — §17 của thiết kế.
--
-- ════════════════════════════════════════════════════════════════════
-- Vì sao cần
-- ════════════════════════════════════════════════════════════════════
--
-- Mọi lỗi nghiêm trọng của đợt này đều có chung một hình dạng: hệ thống báo thành công trong
-- khi kết quả không có thật, và KHÔNG AI biết cho tới khi một khách đến quầy.
--
--   · Hợp đồng `completed` mà gói vẫn `pending`         — phát hiện 24/09, bằng mắt
--   · Phiếu thu không có dòng phân bổ nào               — phát hiện 24/09, bằng mắt
--   · Gói `active` với 0 quyền lợi                      — phát hiện 25/09, bằng một truy vấn tay
--
-- Cả ba đều tồn tại hàng tuần trước khi có người nhìn thấy. Năm view dưới đây biến "có người
-- tình cờ nhìn thấy" thành một con số đọc được bất cứ lúc nào.
--
-- ════════════════════════════════════════════════════════════════════
-- Vì sao là view, không phải bảng kết quả
-- ════════════════════════════════════════════════════════════════════
--
-- Một bảng kết quả cần job ghi, và job ấy có thể chết lặng — đúng loại lỗi mà chính phần đối
-- soát sinh ra để bắt. View luôn nói sự thật tại thời điểm hỏi, không cần ai nuôi.
--
-- Đánh đổi: mỗi lần đọc là một lần quét. Chấp nhận được vì đây là màn vận hành, không phải
-- đường đi của giao dịch, và các bảng liên quan đều đã có index theo tenant.
--
-- Mọi view đều có `tenant_id` ở cột đầu: chúng chạy dưới RLS như bảng gốc, và phần đọc còn lọc
-- tenant một lần nữa ở tầng ứng dụng.

-- ════════════════════════════════════════════════════════════════════
-- 1. Hợp đồng đã hoàn tất mà gói chưa sống
-- ════════════════════════════════════════════════════════════════════
--
-- `completed` phải đồng nghĩa với "gói đã sống". `scheduled` KHÔNG tính là lệch: gói ấy đã
-- được quyết định xong, chỉ chưa tới ngày — xem view số 4 cho phần quá hạn của nó.

CREATE OR REPLACE VIEW v_doi_soat_hop_dong_hoan_tat_goi_chua_song AS
SELECT c.tenant_id,
       c.id            AS contract_id,
       c.contract_no,
       c.completed_at,
       m.id            AS membership_id,
       m.membership_no,
       m.status        AS membership_status,
       m.activation_block_code
  FROM contracts c
  JOIN order_items oi ON oi.order_id = c.order_id AND oi.tenant_id = c.tenant_id
  JOIN memberships m  ON m.order_item_id = oi.id  AND m.tenant_id = c.tenant_id
 WHERE c.workflow_status = 'completed'
   AND m.status NOT IN ('active', 'scheduled', 'cancelled');

-- ════════════════════════════════════════════════════════════════════
-- 2. Phiếu thu không có dòng phân bổ
-- ════════════════════════════════════════════════════════════════════
--
-- `MembershipEligibilityService` tính tỷ lệ đã thu HOÀN TOÀN từ `payment_allocations`. Một
-- phiếu thu không có allocation là tiền đã vào sổ nhưng không đẩy được gói nào qua ngưỡng —
-- trạng thái của mọi phiếu ghi trước 24/09.

CREATE OR REPLACE VIEW v_doi_soat_phieu_thu_chua_phan_bo AS
SELECT p.tenant_id,
       p.id       AS payment_id,
       p.order_id,
       p.amount,
       p.status,
       p.created_at
  FROM payments p
 WHERE p.direction = 'receipt'
   AND p.status IN ('pending', 'confirmed')
   AND NOT EXISTS (SELECT 1 FROM payment_allocations a
                    WHERE a.payment_id = p.id AND a.tenant_id = p.tenant_id);

-- Σ allocation của một phiếu phải bằng đúng số tiền phiếu. Lệch nghĩa là có đường ghi thứ hai
-- mà không ai biết, hoặc một lần phân bổ chạy nửa chừng.
CREATE OR REPLACE VIEW v_doi_soat_phan_bo_lech AS
SELECT p.tenant_id,
       p.id     AS payment_id,
       p.amount AS so_tien_phieu,
       sum(a.gross_amount) AS tong_phan_bo,
       sum(a.gross_amount) - p.amount AS chenh_lech
  FROM payments p
  JOIN payment_allocations a ON a.payment_id = p.id AND a.tenant_id = p.tenant_id
 WHERE p.direction = 'receipt'
 GROUP BY p.tenant_id, p.id, p.amount
HAVING sum(a.gross_amount) <> p.amount;

-- ════════════════════════════════════════════════════════════════════
-- 3. Gói đang sống nhưng không cho làm gì
-- ════════════════════════════════════════════════════════════════════
--
-- Tiêu chí §20 dòng 10: mỗi gói active phải có participant, branch access VÀ entitlement.
-- Thiếu bất cứ thứ nào là một gói khách trả tiền mà không dùng được.

CREATE OR REPLACE VIEW v_doi_soat_goi_song_thieu_du_lieu AS
SELECT m.tenant_id,
       m.id AS membership_id,
       m.membership_no,
       m.status,
       (SELECT count(*) FROM membership_participants x
         WHERE x.membership_id = m.id AND x.tenant_id = m.tenant_id)   AS so_nguoi,
       (SELECT count(*) FROM membership_branch_access x
         WHERE x.membership_id = m.id AND x.tenant_id = m.tenant_id)   AS so_clb,
       (SELECT count(*) FROM membership_entitlements x
         WHERE x.membership_id = m.id AND x.tenant_id = m.tenant_id)   AS so_quyen_loi
  FROM memberships m
 WHERE m.status IN ('active', 'scheduled', 'frozen')
   AND (NOT EXISTS (SELECT 1 FROM membership_participants x
                     WHERE x.membership_id = m.id AND x.tenant_id = m.tenant_id)
     OR NOT EXISTS (SELECT 1 FROM membership_branch_access x
                     WHERE x.membership_id = m.id AND x.tenant_id = m.tenant_id)
     OR NOT EXISTS (SELECT 1 FROM membership_entitlements x
                     WHERE x.membership_id = m.id AND x.tenant_id = m.tenant_id));

-- ════════════════════════════════════════════════════════════════════
-- 4. Gói đã hẹn mà quá hạn chưa được kích hoạt
-- ════════════════════════════════════════════════════════════════════
--
-- `MembershipScheduleService` có thể không chạy. Không có view này thì một job chết lặng chỉ
-- lộ ra khi khách tới tập và bị từ chối.

CREATE OR REPLACE VIEW v_doi_soat_goi_hen_qua_han AS
SELECT m.tenant_id,
       m.id AS membership_id,
       m.membership_no,
       m.scheduled_activation_at,
       now() - m.scheduled_activation_at AS tre_bao_lau
  FROM memberships m
 WHERE m.status = 'scheduled'
   AND m.scheduled_activation_at IS NOT NULL
   AND m.scheduled_activation_at <= now();

-- ════════════════════════════════════════════════════════════════════
-- 5. Gói đang mắc kích hoạt
-- ════════════════════════════════════════════════════════════════════
--
-- Không phải một lỗi hệ thống — là danh sách việc cần làm. Nó ở đây vì một gói mắc mà không ai
-- xử lý sẽ lặng lẽ thành một khách hàng không dùng được thứ đã mua.

CREATE OR REPLACE VIEW v_doi_soat_goi_mac_kich_hoat AS
SELECT m.tenant_id,
       m.id AS membership_id,
       m.membership_no,
       m.activation_block_code,
       m.activation_block_detail,
       m.last_activation_attempt_at
  FROM memberships m
 WHERE m.activation_block_code IS NOT NULL
   AND m.status = 'pending';
