-- Cấp quyền đi kèm V55 (03/11/2026). Chạy SAU V55, có chủ ý (luật dự án: cấp quyền là dữ liệu, migration
-- không tự cấp). Chạy lại được.
--   psql "<chuỗi kết nối>" -v ON_ERROR_STOP=1 -f tools/v55_cap_quyen.sql
-- 1. LEAD_VIEW_ALL, LEAD_SOURCE_MANAGE cho ADMIN / DIRECTOR / MANAGER — đúng những người trước đây được sửa
--    danh mục nguồn và xem màn Lead, để không ai mất quyền khi bỏ gắn cứng.
-- 2. PAYMENT_CONFIRM cho mọi vai trò có PAYMENT_COLLECT — bỏ bước kế toán xác minh (prod đã cấp tay 03/11).
SET search_path = public, pg_catalog;

BEGIN;

INSERT INTO app_role_permissions (tenant_id, role_id, permission_id)
SELECT r.tenant_id, r.id, p.id
  FROM app_roles r JOIN permissions p ON p.code IN ('LEAD_VIEW_ALL', 'LEAD_SOURCE_MANAGE')
 WHERE r.code IN ('ADMIN', 'DIRECTOR', 'MANAGER')
ON CONFLICT (tenant_id, role_id, permission_id) DO NOTHING;

INSERT INTO app_role_permissions (tenant_id, role_id, permission_id)
SELECT x.tenant_id, x.role_id, pc.id
  FROM app_role_permissions x
  JOIN permissions thu ON thu.id = x.permission_id AND thu.code = 'PAYMENT_COLLECT'
  JOIN permissions pc ON pc.code = 'PAYMENT_CONFIRM'
ON CONFLICT (tenant_id, role_id, permission_id) DO NOTHING;

INSERT INTO audit_logs (tenant_id, entity_type, entity_id, action, after_data, reason)
SELECT t.id, 'AppRole', 0, 'ROLE_PERMISSIONS_UPDATE',
       jsonb_build_object('cap', jsonb_build_array('LEAD_VIEW_ALL', 'LEAD_SOURCE_MANAGE', 'PAYMENT_CONFIRM')),
       'tools/v55_cap_quyen.sql'
  FROM tenants t;

COMMIT;
