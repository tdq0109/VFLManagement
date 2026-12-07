-- =============================================================================
-- V78 — Employees punch in / out on their own phone ("Của tôi" › Chấm công): a selfie from the camera plus
-- the GPS position, accepted only within the club's radius.
--
--   1. branches: club position (set by GPS from the club screen) and the punch radius in metres.
--   2. attendance_punches: new source 'mobile' with the position, its accuracy, the distance to the club and
--      the selfie (JPEG, kept as evidence for the manager).
-- Re-runnable.
-- =============================================================================
SET search_path = public, pg_catalog;

-- 1. Club position ------------------------------------------------------------------
ALTER TABLE public.branches
    ADD COLUMN IF NOT EXISTS latitude       numeric(9, 6),
    ADD COLUMN IF NOT EXISTS longitude      numeric(9, 6),
    ADD COLUMN IF NOT EXISTS punch_radius_m integer NOT NULL DEFAULT 100;

DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_branches_position') THEN
    ALTER TABLE public.branches ADD CONSTRAINT ck_branches_position CHECK (
        (latitude IS NULL) = (longitude IS NULL)
        AND (latitude IS NULL OR latitude BETWEEN -90 AND 90)
        AND (longitude IS NULL OR longitude BETWEEN -180 AND 180)
        AND punch_radius_m BETWEEN 20 AND 5000);
  END IF;
END $$;
COMMENT ON COLUMN public.branches.latitude IS 'Club position (WGS84) for phone punches (V78); null = not set.';
COMMENT ON COLUMN public.branches.punch_radius_m IS 'Phone punches are accepted within this distance of the club (V78).';

-- 2. Phone punches ------------------------------------------------------------------
ALTER TABLE public.attendance_punches
    ADD COLUMN IF NOT EXISTS latitude   numeric(9, 6),
    ADD COLUMN IF NOT EXISTS longitude  numeric(9, 6),
    ADD COLUMN IF NOT EXISTS accuracy_m integer,
    ADD COLUMN IF NOT EXISTS distance_m integer,
    ADD COLUMN IF NOT EXISTS photo      bytea;

ALTER TABLE public.attendance_punches DROP CONSTRAINT IF EXISTS ck_attendance_punches_source;
ALTER TABLE public.attendance_punches ADD CONSTRAINT ck_attendance_punches_source
    CHECK (source IN ('face_device', 'kiosk_face', 'qr', 'teaching', 'mobile', 'other'));
COMMENT ON COLUMN public.attendance_punches.photo IS 'Selfie taken with a phone punch (source mobile, V78), JPEG.';
COMMENT ON COLUMN public.attendance_punches.distance_m IS 'Distance from the club when punching by phone (V78).';
