-- =============================================================================
-- V66 — Lớp nhóm: đăng ký từng buổi, giữ đăng ký cả khoá (01/12/2026)
--
--   class_registrations.session_id     NULL = đăng ký cả khoá (như trước); có giá trị = chỉ buổi đó.
--   class_series.cancel_cutoff_minutes Hội viên tự huỷ đăng ký muộn nhất trước giờ học bao nhiêu phút.
--
-- Chỉ thêm cột và thay chỉ mục chống trùng; dữ liệu cũ giữ nguyên. Chạy lại được.
-- =============================================================================
SET search_path = public, pg_catalog;

ALTER TABLE public.class_registrations ADD COLUMN IF NOT EXISTS session_id bigint;
ALTER TABLE public.class_series ADD COLUMN IF NOT EXISTS cancel_cutoff_minutes integer NOT NULL DEFAULT 120;

DO $$ BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid = 'public.class_registrations'::regclass
                                                  AND conname = 'fk_class_registrations_session') THEN
        ALTER TABLE public.class_registrations ADD CONSTRAINT fk_class_registrations_session
            FOREIGN KEY (tenant_id, session_id) REFERENCES public.sessions (tenant_id, id);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid = 'public.class_series'::regclass
                                                  AND conname = 'ck_class_series_cancel_cutoff') THEN
        ALTER TABLE public.class_series ADD CONSTRAINT ck_class_series_cancel_cutoff
            CHECK (cancel_cutoff_minutes BETWEEN 0 AND 10080);
    END IF;
END $$;

DROP INDEX IF EXISTS public.ux_class_registrations_active;
CREATE UNIQUE INDEX ux_class_registrations_active ON public.class_registrations (tenant_id, series_id, customer_id)
    WHERE status = 'registered' AND session_id IS NULL;
CREATE UNIQUE INDEX IF NOT EXISTS ux_class_registrations_buoi ON public.class_registrations (tenant_id, session_id, customer_id)
    WHERE status = 'registered' AND session_id IS NOT NULL;

COMMENT ON TABLE public.class_registrations IS 'CLS-03: đăng ký lớp nhóm, cả khoá (session_id NULL) hoặc từng buổi. Cần gói hội viên có lớp nhóm còn hiệu lực; không trừ lượt; không vượt sĩ số của buổi.';
