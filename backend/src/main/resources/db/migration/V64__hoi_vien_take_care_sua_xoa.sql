-- =============================================================================
-- V64 — Quản lý sửa / xoá lần take care (28/11/2026)
--
-- V63 coi take care là nhật ký chỉ thêm. Nay người có MEMBER_MANAGE được sửa thời điểm, ghi chú hoặc xoá một
-- lần đã ghi (ghi nhầm, ghi trùng). Xoá là xoá mềm (deleted_at): dòng vẫn còn để đối soát, mọi màn bỏ qua nó.
-- Ai sửa / xoá, lúc nào nằm ở các cột dưới và trong audit_logs.
-- Chạy lại được.
-- =============================================================================
SET search_path = public, pg_catalog;

ALTER TABLE public.member_take_cares
    ADD COLUMN IF NOT EXISTS updated_at timestamptz,
    ADD COLUMN IF NOT EXISTS updated_by bigint,
    ADD COLUMN IF NOT EXISTS deleted_at timestamptz,
    ADD COLUMN IF NOT EXISTS deleted_by bigint;

COMMENT ON TABLE public.member_take_cares IS
    'Nhật ký take care hội viên (V63): ai (employee_id), vai trò sale | pt, lúc nào, ghi chú ngắn. '
    'Quản lý sửa (updated_*) / xoá mềm (deleted_*) được từ V64.';

DO $$
BEGIN
  IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'crm_app') THEN
    GRANT UPDATE ON public.member_take_cares TO crm_app;
  END IF;
END $$;
