-- Interim P01 switch + demo packages.
--
-- Run deliberately, per environment:
--   psql -h <host> -U <user> -d <db> -v tenant=1 -f tools/enable_p01_and_demo_packages.sql
--
-- NOT a Flyway migration and not in db/migration on purpose. P01 has not been decided; this
-- opens manual member creation as an interim measure, and an interim measure must not ride
-- along with schema migrations.
--
-- Idempotent: safe to run twice.

\set tenant :tenant
\if :{?tenant}
\else
  \set tenant 1
\endif

BEGIN;

-- ════════════════════════════════════════════════════════════════════
-- 1. P01 — allow manual member creation for this tenant
-- ════════════════════════════════════════════════════════════════════
--
-- Read by MemberCreationPolicyProvider. `configured` must be explicitly true; absent means
-- refuse, never "allow with defaults".
--
--   allowed          -- manual creation is open at all
--   allowNewCustomer -- a manual creation may also create the customer it needs
--
-- TO TURN IT OFF AGAIN (no deploy needed):
--   UPDATE tenants
--      SET settings = settings #- '{member,manualCreation}'
--    WHERE id = <tenant>;
--
-- Or keep the block and flip "allowed" to false, which leaves a record that it was once on.

UPDATE tenants
SET settings = COALESCE(settings, '{}'::jsonb)
             || jsonb_build_object(
                  'member',
                  COALESCE(settings -> 'member', '{}'::jsonb)
                  || jsonb_build_object('manualCreation', jsonb_build_object(
                       'configured',       true,
                       'allowed',          true,
                       'allowNewCustomer', true))),
    updated_at = now()
WHERE id = :tenant;

-- ════════════════════════════════════════════════════════════════════
-- 2. Demo packages
-- ════════════════════════════════════════════════════════════════════
--
-- product_type  ∈ membership | pt_package | class_pack | day_pass | pool_ticket | retail
-- revenue_category ∈ MBS | PT | RETAIL
-- Money is gross (list_price_gross) with tax_rate as a fraction, per the v2 model.

INSERT INTO products (tenant_id, code, name, product_type, revenue_category, is_active,
                      created_at, updated_at)
VALUES
  (:tenant, 'GOI-12T',  'Gói hội viên 12 tháng', 'membership', 'MBS',    true, now(), now()),
  (:tenant, 'GOI-6T',   'Gói hội viên 6 tháng',  'membership', 'MBS',    true, now(), now()),
  (:tenant, 'GOI-1T',   'Gói hội viên 1 tháng',  'membership', 'MBS',    true, now(), now()),
  (:tenant, 'PT-10',    'PT 10 buổi',            'pt_package', 'PT',     true, now(), now()),
  (:tenant, 'PT-30',    'PT 30 buổi',            'pt_package', 'PT',     true, now(), now()),
  (:tenant, 'VE-NGAY',  'Vé tập ngày',           'day_pass',   'MBS',    true, now(), now())
ON CONFLICT DO NOTHING;

-- Version 1 for each, effective from today with no end date.
--
-- activation_payment_ratio is the share of the price that must be paid before the package can
-- be activated; 0 means activation is not gated on payment. P02 governs the real rule, so
-- these demo values are deliberately permissive rather than a statement about policy.
INSERT INTO product_versions (
    tenant_id, product_id, version_no, valid_from, valid_to,
    list_price_gross, tax_rate, duration_months, duration_days, max_participants,
    activation_payment_ratio, max_freeze_count, max_freeze_days,
    cancel_cutoff_minutes, deduct_late_cancel, deduct_no_show, terms,
    created_at, updated_at)
SELECT p.tenant_id, p.id, 1, date_trunc('day', now()), NULL,
       v.price, 0.08, v.months, v.days, 1,
       0, v.freeze_count, v.freeze_days,
       240, true, true, v.terms,
       now(), now()
FROM products p
JOIN (VALUES
    ('GOI-12T', 12000000::numeric, 12, 0,  4, 60, 'Gói demo — 12 tháng, tối đa 60 ngày bảo lưu.'),
    ('GOI-6T',   7000000::numeric,  6, 0,  2, 30, 'Gói demo — 6 tháng, tối đa 30 ngày bảo lưu.'),
    ('GOI-1T',   1500000::numeric,  1, 0,  0,  0, 'Gói demo — 1 tháng, không bảo lưu.'),
    ('PT-10',    9000000::numeric,  0, 90, 0,  0, 'Gói demo — 10 buổi PT, hạn dùng 90 ngày.'),
    ('PT-30',   24000000::numeric,  0, 180, 0, 0, 'Gói demo — 30 buổi PT, hạn dùng 180 ngày.'),
    ('VE-NGAY',   150000::numeric,  0,  1, 0,  0, 'Gói demo — vé tập trong ngày.')
  ) AS v(code, price, months, days, freeze_count, freeze_days, terms)
  ON v.code = p.code
WHERE p.tenant_id = :tenant
  AND NOT EXISTS (SELECT 1 FROM product_versions pv
                  WHERE pv.tenant_id = p.tenant_id AND pv.product_id = p.id);

COMMIT;

-- ════════════════════════════════════════════════════════════════════
-- Check
-- ════════════════════════════════════════════════════════════════════
SELECT 'P01 manualCreation' AS item,
       settings #> '{member,manualCreation}' AS value
FROM tenants WHERE id = :tenant;

SELECT p.code, p.name, p.product_type, pv.list_price_gross, pv.duration_months, pv.duration_days
FROM products p
LEFT JOIN product_versions pv ON pv.product_id = p.id AND pv.tenant_id = p.tenant_id
WHERE p.tenant_id = :tenant
ORDER BY p.code;
