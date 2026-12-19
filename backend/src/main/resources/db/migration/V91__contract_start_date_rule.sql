-- Bug log row 16/17: contract start date rule.
--
--   * Empty start date: the package starts automatically N days after the contract is signed
--     (tenants.settings membership.activation.autoStartDays, 30 for every tenant that has
--     configured activation).
--   * A start date more than N days after signing needs a director's approval, recorded on the
--     order line below. Until approved the package waits in `pending`.
--   * Front desk / CS may activate a waiting package early when the member shows up.

ALTER TABLE public.order_items
    ADD COLUMN IF NOT EXISTS start_approval_status text,
    ADD COLUMN IF NOT EXISTS start_approval_by bigint REFERENCES public.users (id),
    ADD COLUMN IF NOT EXISTS start_approval_at timestamptz,
    ADD COLUMN IF NOT EXISTS start_approval_note text;

ALTER TABLE public.order_items DROP CONSTRAINT IF EXISTS ck_order_items_start_approval;
ALTER TABLE public.order_items ADD CONSTRAINT ck_order_items_start_approval CHECK (
    start_approval_status IS NULL OR start_approval_status IN ('pending', 'approved', 'rejected'));

COMMENT ON COLUMN public.order_items.start_approval_status IS
    'Director approval of a start date beyond membership.activation.autoStartDays: '
    'null = not needed, pending, approved, rejected (start date then falls back to the default).';

CREATE INDEX IF NOT EXISTS ix_order_items_start_approval_pending
    ON public.order_items (tenant_id)
    WHERE start_approval_status = 'pending';

UPDATE public.tenants
   SET settings = jsonb_set(settings, '{membership,activation,autoStartDays}', '30'::jsonb)
 WHERE settings #>> '{membership,activation,configured}' = 'true'
   AND settings #> '{membership,activation,autoStartDays}' IS NULL;

INSERT INTO public.permissions (code, description, created_at, updated_at) VALUES
  ('CONTRACT_START_APPROVE', 'Hợp đồng: duyệt ngày bắt đầu gói xa quá số ngày cho phép kể từ ngày ký.', now(), now()),
  ('MEMBERSHIP_EARLY_ACTIVATE', 'Hội viên: kích hoạt sớm gói đang chờ tới ngày bắt đầu (khách tới tập).', now(), now())
ON CONFLICT (code) DO NOTHING;

INSERT INTO public.app_role_permissions (tenant_id, role_id, permission_id)
SELECT r.tenant_id, r.id, p.id
  FROM public.app_roles r
  JOIN public.permissions p ON p.code = 'CONTRACT_START_APPROVE'
 WHERE r.code IN ('ADMIN', 'DIRECTOR')
   AND NOT EXISTS (SELECT 1 FROM public.app_role_permissions x
                    WHERE x.tenant_id = r.tenant_id AND x.role_id = r.id AND x.permission_id = p.id);

INSERT INTO public.app_role_permissions (tenant_id, role_id, permission_id)
SELECT r.tenant_id, r.id, p.id
  FROM public.app_roles r
  JOIN public.permissions p ON p.code = 'MEMBERSHIP_EARLY_ACTIVATE'
 WHERE r.code IN ('ADMIN', 'DIRECTOR', 'MANAGER', 'RECEPTION')
   AND NOT EXISTS (SELECT 1 FROM public.app_role_permissions x
                    WHERE x.tenant_id = r.tenant_id AND x.role_id = r.id AND x.permission_id = p.id);
