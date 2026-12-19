-- V93 — Guardian details on the profile of a customer under 18 (18/12/2026).
-- Business: a customer under 18 may sign; the contract is no longer refused. The guardian is typed on the
-- child's own profile (no separate customer profile). The older link to a guardian profile
-- (guardian_customer_id, V0) stays and still counts as "has a guardian". guardian_relation (V0) is reused.

ALTER TABLE public.customers ADD COLUMN IF NOT EXISTS guardian_name varchar(150);
ALTER TABLE public.customers ADD COLUMN IF NOT EXISTS guardian_phone varchar(30);
ALTER TABLE public.customers ADD COLUMN IF NOT EXISTS guardian_id_number_encrypted text;

COMMENT ON COLUMN public.customers.guardian_name IS
    'Họ tên người giám hộ của khách dưới 18 tuổi, nhập thẳng ở hồ sơ khách (V93).';
COMMENT ON COLUMN public.customers.guardian_phone IS 'SĐT người giám hộ (V93).';
COMMENT ON COLUMN public.customers.guardian_id_number_encrypted IS
    'CCCD / hộ chiếu người giám hộ, mã hoá AES-GCM như identity_number_encrypted (V93).';

-- V32's ck_customers_guardian allowed guardian_relation only with a linked guardian profile. A typed guardian
-- (guardian_name) carries a relation too.
ALTER TABLE public.customers DROP CONSTRAINT IF EXISTS ck_customers_guardian;
ALTER TABLE public.customers ADD CONSTRAINT ck_customers_guardian CHECK (
    (guardian_customer_id IS NULL OR guardian_customer_id <> id)
    AND (guardian_relation IS NULL OR guardian_customer_id IS NOT NULL OR guardian_name IS NOT NULL));
