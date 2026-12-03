-- =============================================================================
-- V74 — Nhân sự: mã quyền HR_TEAM_VIEW cho quản lý trực tiếp (03/12/2026)
--
-- Quản lý trực tiếp (employee_job_roles.manager_employee_id của vị trí chính) mở được màn Nhân viên
-- nhưng chỉ thấy cấp dưới trực tiếp của mình: danh sách, hồ sơ, đơn nghỉ để duyệt.
-- Mã này KHÔNG cấp cho vai trò: hệ thống tự thêm vào phiên lúc đăng nhập / làm mới phiên khi tài khoản
-- đang là quản lý trực tiếp của ít nhất một người (AuthService). Khai trong catalog để mọi mã quyền
-- mã nguồn kiểm đều có dòng trong permissions. Người có HR_VIEW giữ phạm vi theo CLB như cũ.
-- Chạy lại được.
-- =============================================================================
SET search_path = public, pg_catalog;

INSERT INTO public.permissions (code, description, created_at, updated_at) VALUES
  ('HR_TEAM_VIEW', 'Nhân sự: quản lý trực tiếp xem cấp dưới trực tiếp và duyệt đơn nghỉ của họ (tự có khi được gán làm quản lý trực tiếp, không cần cấp cho vai trò).', now(), now())
ON CONFLICT (code) DO NOTHING;
