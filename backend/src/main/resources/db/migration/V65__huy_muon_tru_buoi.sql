-- =============================================================================
-- V65 — Công tắc "Huỷ muộn thì trừ buổi" ở cấu hình Lịch PT (01/12/2026)
--
--   deduct_late_cancel          NULL = theo thiết lập của từng gói (như trước);
--                               true / false = bật / tắt cho mọi gói, kể cả gói đã bán.
--   late_cancel_cutoff_minutes  Khi bật: huỷ buổi đã xác nhận sát giờ hơn mốc này là huỷ muộn.
--
-- Chỉ thêm cột, không đổi dữ liệu cũ. Chạy lại được.
-- =============================================================================
SET search_path = public, pg_catalog;

ALTER TABLE public.pt_booking_policies
    ADD COLUMN IF NOT EXISTS deduct_late_cancel         boolean,
    ADD COLUMN IF NOT EXISTS late_cancel_cutoff_minutes integer;

DO $$ BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid = 'public.pt_booking_policies'::regclass
                                                  AND conname = 'ck_ptbp_huy_muon') THEN
        ALTER TABLE public.pt_booking_policies ADD CONSTRAINT ck_ptbp_huy_muon CHECK (
            (late_cancel_cutoff_minutes IS NULL OR late_cancel_cutoff_minutes BETWEEN 1 AND 10080)
            AND (deduct_late_cancel IS NOT TRUE OR late_cancel_cutoff_minutes IS NOT NULL));
    END IF;
END $$;
