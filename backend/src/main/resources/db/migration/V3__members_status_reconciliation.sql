-- V3 (BE-03): reconcile members.status against the member-profile domain.
--
-- Domain: members.status IN ('active','blocked','archived').  'frozen', 'expired' and
-- 'cancelled' are MEMBERSHIP PACKAGE states and must never appear on a member profile.
-- The pre-BE-03 HoiVienService mapped the FE slugs tam-dung / het-han / huy onto exactly
-- those three values, so a database created without ck_members_1 may be holding them.
--
-- This migration is deliberately NON-DESTRUCTIVE:
--   * it never UPDATEs members.status  -- turning an unknown value into 'active' would
--     invent a business fact nobody decided;
--   * it never DELETEs a member profile;
--   * it adds the CHECK constraint only when the data already satisfies it.
--
-- When violating rows exist the constraint is NOT added; the rows are copied into a
-- quarantine table for a human to resolve, and the migration still succeeds so the
-- application can start and keep serving reads.

-- 1. Quarantine table (empty in a healthy database).
CREATE TABLE IF NOT EXISTS public.members_status_quarantine (
    member_id      bigint      NOT NULL,
    tenant_id      bigint      NOT NULL,
    found_status   varchar(40) NOT NULL,
    detected_at    timestamptz NOT NULL DEFAULT now(),
    resolved_at    timestamptz,
    resolution     text,
    CONSTRAINT pk_members_status_quarantine PRIMARY KEY (member_id, detected_at)
);

COMMENT ON TABLE public.members_status_quarantine IS
    'BE-03: member rows whose status is outside active/blocked/archived. Report only; '
    'resolve each row deliberately, then re-run the constraint step.';

DO $$
DECLARE
    bad_count bigint;
    has_check boolean;
BEGIN
    SELECT COUNT(*) INTO bad_count
    FROM public.members
    WHERE status NOT IN ('active', 'blocked', 'archived');

    SELECT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.members'::regclass
          AND contype = 'c'
          AND conname = 'ck_members_1'
    ) INTO has_check;

    IF bad_count > 0 THEN
        INSERT INTO public.members_status_quarantine (member_id, tenant_id, found_status)
        SELECT m.id, m.tenant_id, m.status
        FROM public.members m
        WHERE m.status NOT IN ('active', 'blocked', 'archived')
          AND NOT EXISTS (
              SELECT 1 FROM public.members_status_quarantine q
              WHERE q.member_id = m.id AND q.resolved_at IS NULL
          );

        RAISE WARNING
            'BE-03: % member row(s) hold a status outside active/blocked/archived. '
            'They were copied into members_status_quarantine and left UNCHANGED. '
            'ck_members_1 was NOT added. Resolve each row, then add the constraint.',
            bad_count;
    ELSIF has_check THEN
        RAISE NOTICE 'BE-03: members.status is clean and ck_members_1 already exists.';
    ELSE
        ALTER TABLE public.members
            ADD CONSTRAINT ck_members_1
            CHECK (status IN ('active', 'blocked', 'archived'));
        RAISE NOTICE 'BE-03: members.status is clean; ck_members_1 added.';
    END IF;
END
$$;
