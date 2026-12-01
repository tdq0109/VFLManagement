-- =============================================================================
-- V68 — Half-day leave: morning / afternoon / full day (HR SRS v1.1, UC-NS-10, 01/12/2026)
--
-- leave_requests.day_part: full (default, every existing row) | morning | afternoon.
-- A half day is allowed on a one-day request only and counts 0.5 day. starts_at / ends_at keep covering the
-- whole day; day_part says which half. A morning and an afternoon request on the same day do not overlap.
-- Weekly day off (weekly_off) is always a full day.
-- Re-runnable.
-- =============================================================================
SET search_path = public, pg_catalog;

ALTER TABLE public.leave_requests
    ADD COLUMN IF NOT EXISTS day_part varchar(10) NOT NULL DEFAULT 'full';

DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_leave_requests_day_part') THEN
    ALTER TABLE public.leave_requests ADD CONSTRAINT ck_leave_requests_day_part CHECK (
        day_part IN ('full', 'morning', 'afternoon')
        AND (day_part = 'full' OR (leave_type <> 'weekly_off' AND ends_at - starts_at <= interval '1 day')));
  END IF;
END $$;

COMMENT ON COLUMN public.leave_requests.day_part IS
    'full | morning | afternoon (V68). Half day only on a one-day request, counts 0.5 day; weekly_off is always full.';
