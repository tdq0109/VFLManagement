-- Cấp ba mã quyền riêng của hợp đồng (V14) cho các vai trò đang dùng mã cũ.
--
--   psql "<chuỗi kết nối>" -v tenant=1 -f tools/grant_contract_permissions.sql
--
-- ════════════════════════════════════════════════════════════════════
-- Chạy file này KHÔNG đổi hành vi của ai
-- ════════════════════════════════════════════════════════════════════
--
-- Mã nguồn hiện chấp nhận "mã MỚI hoặc mã CŨ" (xem `QuyenHopDong`), nên người đã qua được
-- phép kiểm bằng `ORDER_CREATE`/`SALES_WRITE` vẫn qua được y như trước. File này chỉ thêm mã
-- mới cho họ, để bước gỡ mã cũ sau này không làm ai mất quyền.
--
-- Thứ tự đúng:
--   1. Chạy file này.
--   2. Kiểm truy vấn cuối: mọi vai trò có mã cũ đều đã có mã mới.
--   3. Chỉ khi đó mới gỡ phần mã cũ trong `QuyenHopDong` — một thay đổi mã riêng.
--
-- ════════════════════════════════════════════════════════════════════
-- Ánh xạ
-- ════════════════════════════════════════════════════════════════════
--
--   có ORDER_CREATE hoặc SALES_WRITE  →  thêm CONTRACT_VIEW
--   có ORDER_CREATE                   →  thêm CONTRACT_CREATE
--   có SALES_WRITE                    →  thêm CONTRACT_CONFIRM
--
-- Ánh xạ này giữ nguyên tập việc mỗi vai trò làm được. Nó KHÔNG phải cơ cấu quyền lý tưởng —
-- cái đó cần chủ dự án quyết, ví dụ kế toán nên có CONTRACT_VIEW mà không có CONTRACT_CREATE.
-- Sau khi chạy xong, việc tinh chỉnh là thêm/bớt từng dòng, không còn bị ràng buộc bởi mã cũ.

\set ON_ERROR_STOP on

BEGIN;

WITH anh_xa AS (
    SELECT 'CONTRACT_VIEW'    AS moi, ARRAY['ORDER_CREATE', 'SALES_WRITE'] AS cu
    UNION ALL SELECT 'CONTRACT_CREATE',  ARRAY['ORDER_CREATE']
    UNION ALL SELECT 'CONTRACT_CONFIRM', ARRAY['SALES_WRITE']
)
INSERT INTO app_role_permissions (tenant_id, role_id, permission_id)
SELECT DISTINCT rp.tenant_id, rp.role_id, p_moi.id
  FROM anh_xa a
  JOIN permissions p_cu  ON p_cu.code = ANY (a.cu)
  JOIN permissions p_moi ON p_moi.code = a.moi
  JOIN app_role_permissions rp ON rp.permission_id = p_cu.id
 WHERE rp.tenant_id = :tenant
   AND NOT EXISTS (SELECT 1 FROM app_role_permissions x
                    WHERE x.tenant_id = rp.tenant_id
                      AND x.role_id = rp.role_id
                      AND x.permission_id = p_moi.id);

COMMIT;

-- ════════════════════════════════════════════════════════════════════
-- Kiểm
-- ════════════════════════════════════════════════════════════════════

-- Vai trò nào cầm mã nào.
SELECT r.code AS vai_tro,
       bool_or(p.code = 'CONTRACT_VIEW')    AS contract_view,
       bool_or(p.code = 'CONTRACT_CREATE')  AS contract_create,
       bool_or(p.code = 'CONTRACT_CONFIRM') AS contract_confirm,
       bool_or(p.code = 'ORDER_CREATE')     AS order_create_cu,
       bool_or(p.code = 'SALES_WRITE')      AS sales_write_cu
  FROM app_role_permissions rp
  JOIN app_roles   r ON r.id = rp.role_id AND r.tenant_id = rp.tenant_id
  JOIN permissions p ON p.id = rp.permission_id
 WHERE rp.tenant_id = :tenant
 GROUP BY r.code
HAVING bool_or(p.code IN ('CONTRACT_VIEW', 'CONTRACT_CREATE', 'CONTRACT_CONFIRM',
                          'ORDER_CREATE', 'SALES_WRITE'))
 ORDER BY r.code;

-- Còn vai trò nào có mã cũ mà THIẾU mã mới tương ứng không? (kỳ vọng: 0 dòng)
-- Còn dòng nào ở đây thì CHƯA được gỡ phần mã cũ trong QuyenHopDong.
WITH anh_xa AS (
    SELECT 'CONTRACT_VIEW'    AS moi, ARRAY['ORDER_CREATE', 'SALES_WRITE'] AS cu
    UNION ALL SELECT 'CONTRACT_CREATE',  ARRAY['ORDER_CREATE']
    UNION ALL SELECT 'CONTRACT_CONFIRM', ARRAY['SALES_WRITE']
)
SELECT r.code AS vai_tro, p_cu.code AS ma_cu, a.moi AS ma_moi_con_thieu
  FROM anh_xa a
  JOIN permissions p_cu  ON p_cu.code = ANY (a.cu)
  JOIN permissions p_moi ON p_moi.code = a.moi
  JOIN app_role_permissions rp ON rp.permission_id = p_cu.id
  JOIN app_roles r ON r.id = rp.role_id AND r.tenant_id = rp.tenant_id
 WHERE rp.tenant_id = :tenant
   AND NOT EXISTS (SELECT 1 FROM app_role_permissions x
                    WHERE x.tenant_id = rp.tenant_id
                      AND x.role_id = rp.role_id
                      AND x.permission_id = p_moi.id)
 ORDER BY r.code, a.moi;
