-- =============================================================================
-- V87 — Desk accounts (15/12/2026)
--
-- Each club gets a shared front-desk account that stays signed in on the desk computers, so receptionists
-- no longer sign out / in at every shift. Who is working the desk ("người trực") is confirmed with the
-- receptionist's own login at the start of each scheduled shift and is recorded next to the desk account.
--
--   * users.desk_branch_id         — set = this is the desk account of that club. A desk account is shared,
--                                    so it is never linked to an employee.
--   * audit_logs.operator_employee_id — the receptionist on duty when a desk account wrote the log line.
-- Re-runnable.
-- =============================================================================
SET search_path = public, pg_catalog;

ALTER TABLE public.users ADD COLUMN IF NOT EXISTS desk_branch_id bigint;
COMMENT ON COLUMN public.users.desk_branch_id IS
    'Desk account of this club (V87). Shared by the receptionists, never linked to an employee.';

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fk_users_desk_branch') THEN
    ALTER TABLE public.users ADD CONSTRAINT fk_users_desk_branch
      FOREIGN KEY (tenant_id, desk_branch_id) REFERENCES public.branches (tenant_id, id);
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_users_desk_no_employee') THEN
    ALTER TABLE public.users ADD CONSTRAINT ck_users_desk_no_employee
      CHECK (desk_branch_id IS NULL OR employee_id IS NULL);
  END IF;
END $$;

ALTER TABLE public.audit_logs ADD COLUMN IF NOT EXISTS operator_employee_id bigint;
COMMENT ON COLUMN public.audit_logs.operator_employee_id IS
    'Receptionist on duty when a desk account acted (V87); NULL for personal accounts.';

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fk_audit_logs_operator') THEN
    ALTER TABLE public.audit_logs ADD CONSTRAINT fk_audit_logs_operator
      FOREIGN KEY (tenant_id, operator_employee_id) REFERENCES public.employees (tenant_id, id);
  END IF;
END $$;
