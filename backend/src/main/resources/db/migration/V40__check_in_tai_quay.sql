-- =============================================================================
-- V40 — Check-in tại quầy (đợt D, 22/10/2026): SRS v2.1 CHK-01…07, CHK-10, PTB-06
--
-- Trước V40 một lượt vào cửa (access_visits) bắt buộc có người dùng gói (participant_id) và
-- quyền lợi gói (entitlement_id): chỉ ghi được lượt vào bằng gói hội viên. Đợt D cần ghi thêm
-- ba loại lượt mà khách không có quyền lợi gói nào để gắn vào:
--
--   visit_kind  package     gói hội viên (gói thời hạn / gói lượt)          — CHK-02 (1)(2)
--               trial       vé trải nghiệm MBS (trial_passes)               — CHK-02 (3)
--               pt_booking  lịch PT / buổi thử đã xác nhận trong khung giờ  — CHK-02 (4), CHK-10
--               exception   Quản lý CLB cho vào ngoại lệ, có lý do          — CHK-07
--
-- Mỗi loại tự mang khoá của nó (ck_access_visits_kind), nên một lượt không thể "rỗng".
--
-- access_attempts ghi cả lần bị từ chối (CHK-06). Thêm customer_id: lễ tân tìm khách bằng SĐT /
-- mã khách, khách có thể không có người dùng gói nào (participant) để gắn lượt từ chối vào.
--
-- Bản đầu không có check-out (CHK-05): lượt mới tại cùng CLB đóng lượt còn mở trước đó với
-- checkout_source = 'auto', để chỉ mục "một lượt mở mỗi người mỗi CLB" (V0_1) vẫn đúng.
--
-- Mã quyền CHECKIN_PERFORM / CHECKIN_OVERRIDE đã có trong danh mục từ V30; cấp cho vai trò ở
-- tools/srs_vai_tro_quyen.sql (Lễ tân: CHECKIN_PERFORM; Quản lý CLB: thêm CHECKIN_OVERRIDE).
--
-- QĐ12 (họp 15/10): mặc định mở check-in buổi PT 30 phút trước giờ tập (SRS PTB-06), không
-- phải 60 như V29. Chỉ đổi DEFAULT của cột; dòng luật đã lưu giữ nguyên.
--
-- Chạy lại được (IF NOT EXISTS / DROP CONSTRAINT IF EXISTS).
-- =============================================================================
SET search_path = public, pg_catalog;

-- ═══════════════════ 1. Lượt vào cửa ═══════════════════

ALTER TABLE public.access_visits ALTER COLUMN participant_id DROP NOT NULL;
ALTER TABLE public.access_visits ALTER COLUMN entitlement_id DROP NOT NULL;

ALTER TABLE public.access_visits ADD COLUMN IF NOT EXISTS visit_kind varchar(20) NOT NULL DEFAULT 'package';
ALTER TABLE public.access_visits ADD COLUMN IF NOT EXISTS trial_pass_id bigint REFERENCES public.trial_passes (id);
ALTER TABLE public.access_visits ADD COLUMN IF NOT EXISTS booking_id bigint REFERENCES public.bookings (id);
-- Số lượt đã trừ cho lượt này (BR-80: mỗi ngày mỗi CLB tối đa 1). Sổ lượt vẫn là usage_ledger /
-- trial_pass_uses; cột này để lịch sử và báo cáo đọc không phải nối sổ.
ALTER TABLE public.access_visits ADD COLUMN IF NOT EXISTS units_deducted integer NOT NULL DEFAULT 0;
ALTER TABLE public.access_visits ADD COLUMN IF NOT EXISTS override_reason text;
ALTER TABLE public.access_visits ADD COLUMN IF NOT EXISTS override_by bigint REFERENCES public.users (id);
-- Lượt bị từ chối mà lượt ngoại lệ này "mở" (CHK-07: điều kiện trước là có lượt bị từ chối).
ALTER TABLE public.access_visits ADD COLUMN IF NOT EXISTS denied_attempt_id bigint REFERENCES public.access_attempts (id);

ALTER TABLE public.access_visits DROP CONSTRAINT IF EXISTS ck_access_visits_kind;
ALTER TABLE public.access_visits ADD CONSTRAINT ck_access_visits_kind CHECK (
    (visit_kind = 'package'    AND participant_id IS NOT NULL AND entitlement_id IS NOT NULL)
 OR (visit_kind = 'trial'      AND trial_pass_id IS NOT NULL AND customer_id IS NOT NULL)
 OR (visit_kind = 'pt_booking' AND booking_id IS NOT NULL AND customer_id IS NOT NULL)
 OR (visit_kind = 'exception'  AND customer_id IS NOT NULL AND override_by IS NOT NULL
                               AND override_reason IS NOT NULL AND btrim(override_reason) <> ''));

ALTER TABLE public.access_visits DROP CONSTRAINT IF EXISTS ck_access_visits_units;
-- Lượt ngoại lệ không trừ lượt (BR-82).
ALTER TABLE public.access_visits ADD CONSTRAINT ck_access_visits_units CHECK (
    units_deducted >= 0 AND (visit_kind <> 'exception' OR units_deducted = 0));

-- Lịch sử vào cửa của một khách; lượt trong ngày của một CLB (màn quầy, chống quét trùng).
CREATE INDEX IF NOT EXISTS ix_access_visits_customer
    ON public.access_visits (tenant_id, customer_id, checked_in_at DESC);
CREATE INDEX IF NOT EXISTS ix_access_visits_branch_day
    ON public.access_visits (tenant_id, branch_id, checked_in_at DESC);
-- Một buổi PT gắn tối đa một lượt vào cửa (PTB-06).
CREATE UNIQUE INDEX IF NOT EXISTS ux_access_visits_booking
    ON public.access_visits (tenant_id, booking_id) WHERE booking_id IS NOT NULL;

COMMENT ON COLUMN public.access_visits.visit_kind IS
    'package | trial | pt_booking | exception (V40, CHK-02/07/10). Lượt ngoại lệ không trừ lượt.';

-- ═══════════════════ 2. Lượt bị từ chối ═══════════════════

ALTER TABLE public.access_attempts ADD COLUMN IF NOT EXISTS customer_id bigint REFERENCES public.customers (id);
ALTER TABLE public.access_attempts ADD COLUMN IF NOT EXISTS trial_pass_id bigint REFERENCES public.trial_passes (id);
-- Lý do đọc được cho lễ tân, kèm mã (reason_code) trong bộ mã thống nhất (BR-81).
ALTER TABLE public.access_attempts ADD COLUMN IF NOT EXISTS reason_detail text;

CREATE INDEX IF NOT EXISTS ix_access_attempts_customer
    ON public.access_attempts (tenant_id, customer_id, attempted_at DESC);
CREATE INDEX IF NOT EXISTS ix_access_attempts_branch_day
    ON public.access_attempts (tenant_id, branch_id, attempted_at DESC);

-- ═══════════════════ 3. Lịch PT: mặc định mở check-in theo QĐ12 ═══════════════════

ALTER TABLE public.pt_booking_policies ALTER COLUMN checkin_open_minutes SET DEFAULT 30;
