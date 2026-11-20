-- Cấp quyền đi kèm V60 — máy chấm công khuôn mặt (16/11/2026). Chạy SAU V60, có chủ ý (luật dự án: cấp quyền là
-- dữ liệu, migration không tự cấp). Chạy lại được.
--   psql "<chuỗi kết nối>" -v ON_ERROR_STOP=1 -f tools/v60_cap_quyen.sql
-- 1. FACE_DEVICE_MANAGE + FACE_PERSON_MAP cho ADMIN / DIRECTOR / MANAGER: khai báo máy, xem nhật ký, ghép người,
--    xử lý lại sự kiện.
-- 2. FACE_PERSON_MAP cho mọi vai trò đang check-in tại quầy (CHECKIN_PERFORM) — lễ tân ghép người trên máy với
--    khách. Trừ vai trò THIET_BI (tài khoản của chính máy, tạo khi khai báo máy).
-- Gỡ / thêm về sau ở màn Vai trò & quyền.
SET search_path = public, pg_catalog;

BEGIN;

INSERT INTO app_role_permissions (tenant_id, role_id, permission_id)
SELECT r.tenant_id, r.id, p.id
  FROM app_roles r JOIN permissions p ON p.code IN ('FACE_DEVICE_MANAGE', 'FACE_PERSON_MAP')
 WHERE r.code IN ('ADMIN', 'DIRECTOR', 'MANAGER')
   AND NOT EXISTS (SELECT 1 FROM app_role_permissions x
                    WHERE x.tenant_id = r.tenant_id AND x.role_id = r.id AND x.permission_id = p.id);

INSERT INTO app_role_permissions (tenant_id, role_id, permission_id)
SELECT DISTINCT x.tenant_id, x.role_id, fm.id
  FROM app_role_permissions x
  JOIN permissions ck ON ck.id = x.permission_id AND ck.code IN ('CHECKIN_PERFORM', 'ACCESS_CHECKIN')
  JOIN app_roles r ON r.tenant_id = x.tenant_id AND r.id = x.role_id AND r.code <> 'THIET_BI'
  JOIN permissions fm ON fm.code = 'FACE_PERSON_MAP'
 WHERE NOT EXISTS (SELECT 1 FROM app_role_permissions y
                    WHERE y.tenant_id = x.tenant_id AND y.role_id = x.role_id AND y.permission_id = fm.id);

INSERT INTO audit_logs (tenant_id, entity_type, entity_id, action, after_data, reason)
SELECT t.id, 'AppRole', 0, 'ROLE_PERMISSIONS_UPDATE',
       jsonb_build_object('cap', jsonb_build_array('FACE_DEVICE_MANAGE', 'FACE_PERSON_MAP')),
       'tools/v60_cap_quyen.sql'
  FROM tenants t;

COMMIT;
