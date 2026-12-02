-- Cấp quyền đi kèm V67 — duyệt và tự duyệt yêu cầu thay đổi gói (01/12/2026). Chạy SAU V67, có chủ ý (luật dự án: cấp
-- quyền là dữ liệu, migration không tự cấp). Chạy lại được.
--   psql "<chuỗi kết nối>" -v ON_ERROR_STOP=1 -f tools/v67_cap_quyen.sql
-- PACKAGE_CHANGE_APPROVE + PACKAGE_CHANGE_SELF_APPROVE cho Lễ tân và cấp Quản lý trở lên.
-- Gỡ / thêm về sau ở màn Vai trò & quyền.
SET search_path = public, pg_catalog;

BEGIN;

INSERT INTO app_role_permissions (tenant_id, role_id, permission_id)
SELECT r.tenant_id, r.id, p.id
  FROM app_roles r JOIN permissions p ON p.code IN ('PACKAGE_CHANGE_APPROVE', 'PACKAGE_CHANGE_SELF_APPROVE')
 WHERE r.code IN ('RECEPTION', 'MANAGER', 'DIRECTOR', 'ADMIN')
   AND NOT EXISTS (SELECT 1 FROM app_role_permissions x
                    WHERE x.tenant_id = r.tenant_id AND x.role_id = r.id AND x.permission_id = p.id);

INSERT INTO audit_logs (tenant_id, entity_type, entity_id, action, after_data, reason)
SELECT t.id, 'AppRole', 0, 'ROLE_PERMISSIONS_UPDATE',
       jsonb_build_object('cap', jsonb_build_array('PACKAGE_CHANGE_APPROVE', 'PACKAGE_CHANGE_SELF_APPROVE')),
       'tools/v67_cap_quyen.sql'
  FROM tenants t;

COMMIT;
