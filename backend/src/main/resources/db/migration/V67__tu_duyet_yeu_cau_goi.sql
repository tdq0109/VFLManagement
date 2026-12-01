-- =============================================================================
-- V67 — Nhân viên được duyệt yêu cầu thay đổi gói do chính mình gửi (01/12/2026)
--
-- Trước đây người gửi không bao giờ tự duyệt được (BR-29). Chủ dự án đổi: tự duyệt là một quyền
-- riêng PACKAGE_CHANGE_SELF_APPROVE, bật / tắt ở màn Vai trò & quyền; cấp sẵn (kèm quyền duyệt) cho
-- Lễ tân và cấp Quản lý trở lên. Hội viên trên Mini App không có đường duyệt nên không đổi gì.
-- Cấp quyền ngay trong migration theo yêu cầu "cài sẵn" của chủ dự án. Chạy lại được.
-- =============================================================================
SET search_path = public, pg_catalog;

INSERT INTO permissions (code, description, created_at, updated_at) VALUES
  ('PACKAGE_CHANGE_SELF_APPROVE',
   'Tự duyệt yêu cầu thay đổi gói do chính mình gửi (cần kèm quyền duyệt PACKAGE_CHANGE_APPROVE).', now(), now())
ON CONFLICT (code) DO NOTHING;

INSERT INTO app_role_permissions (tenant_id, role_id, permission_id)
SELECT r.tenant_id, r.id, p.id
  FROM app_roles r
  JOIN permissions p ON p.code IN ('PACKAGE_CHANGE_APPROVE', 'PACKAGE_CHANGE_SELF_APPROVE')
 WHERE r.code IN ('RECEPTION', 'MANAGER', 'DIRECTOR', 'ADMIN')
   AND NOT EXISTS (SELECT 1 FROM app_role_permissions x
                    WHERE x.tenant_id = r.tenant_id AND x.role_id = r.id AND x.permission_id = p.id);
