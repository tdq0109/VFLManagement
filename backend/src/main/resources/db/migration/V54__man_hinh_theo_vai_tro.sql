-- =============================================================================
-- V54 — Bật / tắt màn hình theo vai trò (02/11/2026)
--
-- Admin (quyền ROLE_PERMISSION_MANAGE, màn Vai trò & quyền) chọn màn nào hiện trên menu của từng vai trò,
-- và màn mở ra khi đăng nhập. Trước đây việc này gắn cứng trong frontend (navigation.ts: ẩn "Hiệu suất của
-- tôi", "Gói sắp hết hạn" với Lễ tân; "Báo cáo chốt ngày", "Gói sắp hết hạn" với Sale; "Bán vé ngày" lên đầu
-- với Lễ tân) — chuyển thành dữ liệu với đúng giá trị đó.
--
--   * app_roles.hidden_screens — đường dẫn màn (href menu, vd '/tai-tuc') ẩn với vai trò này.
--     Người giữ nhiều vai trò: màn bị ẩn chỉ khi MỌI vai trò của họ đều ẩn nó (hiện là cộng dồn, như quyền).
--   * app_roles.home_screen — màn mở ra khi đăng nhập / vào '/' (NULL = màn đầu tiên trên menu).
-- Đây là lớp HIỂN THỊ: quyền thật vẫn do mã quyền quyết định ở backend. Chạy lại được.
-- =============================================================================
SET search_path = public, pg_catalog;

ALTER TABLE public.app_roles ADD COLUMN IF NOT EXISTS hidden_screens text[] NOT NULL DEFAULT '{}';
ALTER TABLE public.app_roles ADD COLUMN IF NOT EXISTS home_screen varchar(100);
COMMENT ON COLUMN public.app_roles.hidden_screens IS
    'Màn (href menu) ẩn với vai trò này — chỉnh ở màn Vai trò & quyền (V54).';
COMMENT ON COLUMN public.app_roles.home_screen IS
    'Màn mở ra khi đăng nhập; NULL = màn đầu tiên trên menu (V54).';

UPDATE public.app_roles SET hidden_screens = ARRAY['/lead/cua-toi', '/tai-tuc'], home_screen = '/ban-hang/quay'
 WHERE code = 'RECEPTION' AND hidden_screens = '{}' AND home_screen IS NULL;
UPDATE public.app_roles SET hidden_screens = ARRAY['/bao-cao-ngay', '/tai-tuc']
 WHERE code = 'SALE' AND hidden_screens = '{}';
