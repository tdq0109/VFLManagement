-- =============================================================================
-- V53 — Cơ chế "Làm việc ở mọi CLB" (01/11/2026)
--
-- Sale bán ở mọi CLB. Thay vì gắn cứng theo vai trò trong code, đây là cờ bật / tắt được:
--   * app_roles.all_branches — theo VAI TRÒ (màn Vai trò & quyền, quyền ROLE_PERMISSION_MANAGE).
--     Bật thì người giữ vai trò đó (ở CLB nào cũng vậy) được tính là có vai trò này tại MỌI CLB đang
--     hoạt động, và chọn được "Tất cả CLB". CLB mở thêm về sau tự có — không phải cấp tay.
--   * employees.all_branches_override — NGOẠI LỆ từng người (màn Nhân viên, Giám đốc trở lên):
--     true = mọi CLB dù vai trò không bật; false = chỉ CLB đã gán dù vai trò có bật; NULL = theo vai trò.
-- Phạm vi được tính lúc đăng nhập / làm mới phiên (AuthService), không cấp thêm dòng user_branch_roles.
-- Mặc định bật cho vai trò SALE. Chạy lại được.
-- =============================================================================
SET search_path = public, pg_catalog;

ALTER TABLE public.app_roles ADD COLUMN IF NOT EXISTS all_branches boolean NOT NULL DEFAULT false;
COMMENT ON COLUMN public.app_roles.all_branches IS
    'Làm việc ở mọi CLB: người giữ vai trò này được tính có vai trò tại mọi CLB đang hoạt động (V53).';

ALTER TABLE public.employees ADD COLUMN IF NOT EXISTS all_branches_override boolean;
COMMENT ON COLUMN public.employees.all_branches_override IS
    'Ngoại lệ phạm vi CLB của từng người: true = mọi CLB, false = chỉ CLB đã gán, NULL = theo vai trò (V53).';

UPDATE public.app_roles SET all_branches = true WHERE code = 'SALE' AND NOT all_branches;
