-- Cấp RECONCILIATION_VIEW (V15) cho các vai trò quản trị.
--
--   psql "<chuỗi kết nối>" -v tenant=1 -f tools/grant_reconciliation_view.sql
--
-- Bảng đối soát gộp tiền, hợp đồng và gói của TOÀN đơn vị, nên đây là quyền cấp đơn vị, không
-- cấp CLB: một trưởng CLB xem được là xem được doanh thu CLB khác. Mặc định dưới đây là ADMIN
-- và DIRECTOR. Sửa danh sách nếu chủ dự án chốt khác.
--
-- Chưa chạy file này thì màn /doi-soat trả lời "cần quyền..." cho mọi người — kể cả tài khoản
-- giữ đủ mọi mã khác. Đó là hành vi đúng của một mã chưa được cấp, không phải một lỗi.

\set ON_ERROR_STOP on

BEGIN;

INSERT INTO app_role_permissions (tenant_id, role_id, permission_id)
SELECT r.tenant_id, r.id, p.id
  FROM app_roles r
  CROSS JOIN permissions p
 WHERE p.code = 'RECONCILIATION_VIEW'
   AND r.tenant_id = :tenant
   AND r.code IN ('ADMIN', 'DIRECTOR')
   AND NOT EXISTS (SELECT 1 FROM app_role_permissions x
                    WHERE x.tenant_id = r.tenant_id
                      AND x.role_id = r.id
                      AND x.permission_id = p.id);

COMMIT;

-- Kiểm: vai trò nào đang cầm mã này.
SELECT r.code AS vai_tro
  FROM app_role_permissions rp
  JOIN app_roles   r ON r.id = rp.role_id AND r.tenant_id = rp.tenant_id
  JOIN permissions p ON p.id = rp.permission_id
 WHERE p.code = 'RECONCILIATION_VIEW'
   AND rp.tenant_id = :tenant
 ORDER BY r.code;
