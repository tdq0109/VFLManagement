-- =============================================================================
-- V86 — Fee products for transfer / upgrade / freeze, and free uses per package (decision of 15/12/2026).
--
-- 1. service_fee_kind gains 'upgrade': the upgrade fee is its own fee order, next to the top-up order
--    (orders.upgrade_fee_request_id).
-- 2. products.free_*_uses: how many times a membership / PT package may use the service for free.
--    NULL = follow the company setting (tenants.settings.membership.freeServiceUses, default 1 each).
-- 3. Each company gets the three fee products (prices exclude VAT; 8% VAT gives the sheet prices):
--      CN  Phí chuyển nhượng  500 000 → 540 000 incl. VAT
--      NC  Phí nâng cấp     1 000 000 → 1 080 000 incl. VAT
--      BL  Phí bảo lưu        185 185 → 200 000 incl. VAT, charged per month of freeze
--    Skipped where the company already sells a fee product of that kind, or already uses the code.
-- =============================================================================
SET search_path = public, pg_catalog;

ALTER TABLE public.products DROP CONSTRAINT IF EXISTS ck_products_service_fee_kind;
ALTER TABLE public.products ADD CONSTRAINT ck_products_service_fee_kind CHECK (
    service_fee_kind IS NULL
    OR (product_type = 'service_fee' AND service_fee_kind IN ('freeze', 'transfer', 'extension', 'upgrade')));

-- The upgrade fee order points back to its request here; orders.change_request_id keeps one order per
-- request (ux_orders_change_request), which for an upgrade is the top-up.
ALTER TABLE public.orders ADD COLUMN IF NOT EXISTS upgrade_fee_request_id bigint
    REFERENCES public.membership_change_requests (id);
CREATE UNIQUE INDEX IF NOT EXISTS ux_orders_upgrade_fee_request
    ON public.orders (tenant_id, upgrade_fee_request_id)
    WHERE upgrade_fee_request_id IS NOT NULL AND status <> 'cancelled';
ALTER TABLE public.orders DROP CONSTRAINT IF EXISTS ck_orders_upgrade_fee_kind;
ALTER TABLE public.orders ADD CONSTRAINT ck_orders_upgrade_fee_kind
    CHECK (upgrade_fee_request_id IS NULL OR order_kind = 'service_fee');

ALTER TABLE public.products ADD COLUMN IF NOT EXISTS free_transfer_uses smallint;
ALTER TABLE public.products ADD COLUMN IF NOT EXISTS free_upgrade_uses smallint;
ALTER TABLE public.products ADD COLUMN IF NOT EXISTS free_freeze_uses smallint;
ALTER TABLE public.products DROP CONSTRAINT IF EXISTS ck_products_free_uses;
ALTER TABLE public.products ADD CONSTRAINT ck_products_free_uses CHECK (
    (free_transfer_uses IS NULL OR free_transfer_uses BETWEEN 0 AND 99)
    AND (free_upgrade_uses IS NULL OR free_upgrade_uses BETWEEN 0 AND 99)
    AND (free_freeze_uses IS NULL OR free_freeze_uses BETWEEN 0 AND 99));

COMMENT ON COLUMN public.products.free_transfer_uses IS
    'Free transfers per package of this product; NULL = company setting membership.freeServiceUses.transfer';
COMMENT ON COLUMN public.products.free_upgrade_uses IS
    'Free upgrades per package (counted along the upgrade chain); NULL = company setting';
COMMENT ON COLUMN public.products.free_freeze_uses IS
    'Free freezes per package; NULL = company setting';

WITH fee(code, name, kind, net) AS (
    VALUES ('CN', 'Phí chuyển nhượng', 'transfer', 500000::numeric),
           ('NC', 'Phí nâng cấp', 'upgrade', 1000000::numeric),
           ('BL', 'Phí bảo lưu (mỗi tháng)', 'freeze', 185185::numeric)
), added AS (
    INSERT INTO public.products (tenant_id, code, name, product_type, revenue_category, requires_contract,
                                 service_fee_kind, is_active)
    SELECT t.id, f.code, f.name, 'service_fee', 'RETAIL', false, f.kind, true
      FROM public.tenants t
      CROSS JOIN fee f
     WHERE NOT EXISTS (SELECT 1 FROM public.products p
                        WHERE p.tenant_id = t.id AND p.is_active AND p.service_fee_kind = f.kind)
       AND NOT EXISTS (SELECT 1 FROM public.products p WHERE p.tenant_id = t.id AND p.code = f.code)
    RETURNING id, tenant_id, code
)
INSERT INTO public.product_versions (tenant_id, product_id, version_no, valid_from, list_price_gross, tax_rate,
                                     duration_months, duration_days)
SELECT a.tenant_id, a.id, 1, now(), f.net, 0.08, 0, 0
  FROM added a JOIN fee f ON f.code = a.code;
