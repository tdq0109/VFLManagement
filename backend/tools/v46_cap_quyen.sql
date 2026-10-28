-- Cấp 9 mã quyền của V46 cho vai trò — đúng như trên DB local (dump 28/10/2026).
-- Chạy SAU V46, có chủ ý (luật dự án: cấp quyền là dữ liệu, migration không tự cấp). Chạy lại được.
--   psql "<chuỗi kết nối>" -v ON_ERROR_STOP=1 -f tools/v46_cap_quyen.sql
SET search_path = public, pg_catalog;

WITH cap(role_code, perm_code) AS (VALUES
  ('ADMIN','CLASS_BOOK'), ('MANAGER','CLASS_BOOK'), ('RECEPTION','CLASS_BOOK'), ('SALE','CLASS_BOOK'),
  ('ADMIN','CLASS_MANAGE'), ('DIRECTOR','CLASS_MANAGE'), ('MANAGER','CLASS_MANAGE'),
  ('ACCOUNTANT','DASHBOARD_VIEW'), ('ADMIN','DASHBOARD_VIEW'), ('DIRECTOR','DASHBOARD_VIEW'), ('LEADER','DASHBOARD_VIEW'),
  ('ACCOUNTANT','ORDER_PUBLISH'), ('ADMIN','ORDER_PUBLISH'), ('DIRECTOR','ORDER_PUBLISH'), ('SALE','ORDER_PUBLISH'),
  ('ACCOUNTANT','ORDER_VERIFY'), ('ADMIN','ORDER_VERIFY'), ('DIRECTOR','ORDER_VERIFY'), ('SALE','ORDER_VERIFY'),
  ('ACCOUNTANT','PAYMENT_RECONCILE_MONTH'), ('ADMIN','PAYMENT_RECONCILE_MONTH'), ('CHIEF_ACCOUNTANT','PAYMENT_RECONCILE_MONTH'),
  ('ADMIN','POS_SUPERVISE'), ('DIRECTOR','POS_SUPERVISE'), ('LEADER','POS_SUPERVISE'),
  ('ADMIN','SCHEDULE_MANAGE'), ('COACH','SCHEDULE_MANAGE'), ('DIRECTOR','SCHEDULE_MANAGE'), ('LEADER','SCHEDULE_MANAGE'),
  ('ADMIN','SCHEDULE_VIEW'), ('COACH','SCHEDULE_VIEW'), ('DIRECTOR','SCHEDULE_VIEW'), ('LEADER','SCHEDULE_VIEW'), ('STAFF','SCHEDULE_VIEW')
)
INSERT INTO app_role_permissions (tenant_id, role_id, permission_id)
SELECT r.tenant_id, r.id, p.id
  FROM cap c
  JOIN app_roles r ON r.code = c.role_code
  JOIN permissions p ON p.code = c.perm_code
 WHERE NOT EXISTS (SELECT 1 FROM app_role_permissions x
                    WHERE x.tenant_id = r.tenant_id AND x.role_id = r.id AND x.permission_id = p.id);
