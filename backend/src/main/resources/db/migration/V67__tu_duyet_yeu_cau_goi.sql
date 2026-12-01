-- =============================================================================
-- V67 — Nhân viên được duyệt yêu cầu thay đổi gói do chính mình gửi (01/12/2026)
--
-- Trước đây người gửi không bao giờ tự duyệt được (BR-29). Chủ dự án đổi: tự duyệt là một quyền
-- riêng PACKAGE_CHANGE_SELF_APPROVE, bật / tắt ở màn Vai trò & quyền. Hội viên trên Mini App không có
-- đường duyệt nên không đổi gì. Migration chỉ thêm mã; cấp sẵn cho Lễ tân và cấp Quản lý trở lên bằng
-- tools/v67_cap_quyen.sql. Chạy lại được.
-- =============================================================================
SET search_path = public, pg_catalog;

INSERT INTO permissions (code, description, created_at, updated_at) VALUES
  ('PACKAGE_CHANGE_SELF_APPROVE',
   'Tự duyệt yêu cầu thay đổi gói do chính mình gửi (cần kèm quyền duyệt PACKAGE_CHANGE_APPROVE).', now(), now())
ON CONFLICT (code) DO NOTHING;
