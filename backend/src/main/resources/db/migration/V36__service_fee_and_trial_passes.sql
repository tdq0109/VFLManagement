-- Đợt E (kế hoạch 2 tuần sau họp 15/10/2026), việc 23 + 24.
--
--   Việc 23 — ORD-06, PRD-02: phí dịch vụ, cờ "cần hợp đồng" của sản phẩm, trạng thái phiên bản giá.
--   Việc 24 — CRM-08, PRD-01, CHK-05, JOB-14 (QĐ9): vé trải nghiệm nhiều loại.
--
-- Số V36 theo kế hoạch (V28–V35 dành cho đợt A0–D). Mọi lệnh viết lặp lại được (IF NOT EXISTS /
-- DROP ... IF EXISTS) để chạy được cả trên DB dựng từ repo lẫn bản sao Supabase.

-- ═══════════════════ 1. Loại sản phẩm: thêm phí dịch vụ và vé trải nghiệm ═══════════════════

ALTER TABLE public.products DROP CONSTRAINT IF EXISTS ck_products_1;
ALTER TABLE public.products ADD CONSTRAINT ck_products_1
    CHECK (product_type IN ('membership', 'pt_package', 'class_pack', 'day_pass', 'pool_ticket', 'retail',
                            'service_fee', 'trial_pass'));

-- PRD-01 "có cần hợp đồng". BR-51: gói thời hạn, gói PT (và combo, gói gia đình — cùng loại
-- membership / pt_package ở hệ này) cần hợp đồng; vé lượt, phí dịch vụ, vé trải nghiệm thì không.
ALTER TABLE public.products ADD COLUMN IF NOT EXISTS requires_contract boolean NOT NULL DEFAULT false;
UPDATE public.products SET requires_contract = true
 WHERE product_type IN ('membership', 'pt_package') AND requires_contract = false;

ALTER TABLE public.products DROP CONSTRAINT IF EXISTS ck_products_requires_contract;
ALTER TABLE public.products ADD CONSTRAINT ck_products_requires_contract
    CHECK (product_type NOT IN ('service_fee', 'trial_pass') OR requires_contract = false);

-- ═══════════════════ 2. Phiên bản giá: trạng thái + cấu hình vé trải nghiệm ═══════════════════

-- PRD-02: Nháp → Đang hiệu lực → Hết hiệu lực. `valid_from/valid_to` vẫn là nguồn sự thật về thời
-- gian (đơn và hợp đồng kiểm cửa sổ này); `status` là nhãn để đọc và để chặn sửa, được job đồng bộ.
ALTER TABLE public.product_versions ADD COLUMN IF NOT EXISTS status varchar(20) NOT NULL DEFAULT 'active';
UPDATE public.product_versions SET status = CASE
        WHEN valid_from > now() THEN 'draft'
        WHEN valid_to IS NOT NULL AND valid_to <= now() THEN 'expired'
        ELSE 'active'
    END;
ALTER TABLE public.product_versions DROP CONSTRAINT IF EXISTS ck_product_versions_status;
ALTER TABLE public.product_versions ADD CONSTRAINT ck_product_versions_status
    CHECK (status IN ('draft', 'active', 'expired'));

-- CRM-08 / RV-T22: cấu hình vé nằm trên phiên bản (BR-36: vé đã cấp chụp lại cấu hình lúc cấp).
--   trial_service    mbs (gym / bơi tự do, vào cửa) | pt | class (đặt buổi thử có lịch)
--   trial_mode       sessions (N buổi) | days (N ngày)
--   trial_units      số buổi — vé theo buổi
--   trial_days       số ngày — vé theo thời hạn
--   trial_day_basis  issue (tính từ ngày cấp) | first_use (tính từ lần dùng đầu) — vé theo thời hạn
--   trial_valid_days hạn dùng tính từ ngày cấp: vé theo buổi, hoặc vé "từ lần dùng đầu" chưa dùng
-- Số lần mỗi khách được nhận (RV-T21) dùng cột purchase_limit_per_customer có sẵn.
ALTER TABLE public.product_versions ADD COLUMN IF NOT EXISTS trial_service varchar(10);
ALTER TABLE public.product_versions ADD COLUMN IF NOT EXISTS trial_mode varchar(10);
ALTER TABLE public.product_versions ADD COLUMN IF NOT EXISTS trial_units integer;
ALTER TABLE public.product_versions ADD COLUMN IF NOT EXISTS trial_days integer;
ALTER TABLE public.product_versions ADD COLUMN IF NOT EXISTS trial_day_basis varchar(10);
ALTER TABLE public.product_versions ADD COLUMN IF NOT EXISTS trial_valid_days integer;

ALTER TABLE public.product_versions DROP CONSTRAINT IF EXISTS ck_product_versions_trial;
ALTER TABLE public.product_versions ADD CONSTRAINT ck_product_versions_trial CHECK (
        (trial_service IS NULL OR trial_service IN ('mbs', 'pt', 'class'))
    AND (trial_mode IS NULL OR trial_mode IN ('sessions', 'days'))
    AND (trial_day_basis IS NULL OR trial_day_basis IN ('issue', 'first_use'))
    AND (trial_units IS NULL OR trial_units > 0)
    AND (trial_days IS NULL OR trial_days > 0)
    AND (trial_valid_days IS NULL OR trial_valid_days > 0)
    AND (trial_mode IS DISTINCT FROM 'sessions' OR trial_units IS NOT NULL)
    AND (trial_mode IS DISTINCT FROM 'days' OR (trial_days IS NOT NULL AND trial_day_basis IS NOT NULL))
    AND ((trial_service IS NULL) = (trial_mode IS NULL)));

-- ═══════════════════ 3. Đơn phí dịch vụ (ORD-06) ═══════════════════

ALTER TABLE public.orders ADD COLUMN IF NOT EXISTS order_kind varchar(20) NOT NULL DEFAULT 'sale';
ALTER TABLE public.orders DROP CONSTRAINT IF EXISTS ck_orders_kind;
ALTER TABLE public.orders ADD CONSTRAINT ck_orders_kind CHECK (order_kind IN ('sale', 'service_fee'));

-- "Mỗi yêu cầu chỉ sinh một đơn phí" — khoá bằng UNIQUE, không bằng lệnh kiểm trước. Đơn đã
-- hủy không giữ chỗ: hủy đơn lập sai thì lập lại được cho cùng yêu cầu.
ALTER TABLE public.orders ADD COLUMN IF NOT EXISTS change_request_id bigint
    REFERENCES public.membership_change_requests (id);
CREATE UNIQUE INDEX IF NOT EXISTS ux_orders_change_request
    ON public.orders (tenant_id, change_request_id)
    WHERE change_request_id IS NOT NULL AND status <> 'cancelled';
ALTER TABLE public.orders DROP CONSTRAINT IF EXISTS ck_orders_change_request_kind;
ALTER TABLE public.orders ADD CONSTRAINT ck_orders_change_request_kind
    CHECK (change_request_id IS NULL OR order_kind = 'service_fee');

-- ═══════════════════ 4. Vé trải nghiệm (đối tượng dữ liệu "Vé trải nghiệm", mục 6.17) ═══════════════════

CREATE TABLE IF NOT EXISTS public.trial_passes (
    id bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    tenant_id bigint NOT NULL REFERENCES public.tenants (id),
    code varchar(20) NOT NULL,
    product_id bigint NOT NULL REFERENCES public.products (id),
    product_version_id bigint NOT NULL REFERENCES public.product_versions (id),
    customer_id bigint NOT NULL REFERENCES public.customers (id),
    lead_id bigint REFERENCES public.leads (id),
    branch_id bigint NOT NULL REFERENCES public.branches (id),
    -- Chụp lại cấu hình của phiên bản lúc cấp.
    service varchar(10) NOT NULL,
    mode varchar(10) NOT NULL,
    units_total integer,
    units_used integer NOT NULL DEFAULT 0,
    days_total integer,
    day_basis varchar(10),
    price_gross numeric(18,2) NOT NULL DEFAULT 0,
    order_id bigint REFERENCES public.orders (id),
    order_item_id bigint REFERENCES public.order_items (id),
    status varchar(20) NOT NULL,
    issued_at timestamptz NOT NULL DEFAULT now(),
    issued_by bigint NOT NULL REFERENCES public.users (id),
    first_used_at timestamptz,
    -- Mốc LOẠI TRỪ, cùng cách hiểu với product_versions.valid_to.
    valid_to timestamptz,
    used_up_at timestamptz,
    expired_at timestamptz,
    cancelled_at timestamptz,
    cancelled_by bigint REFERENCES public.users (id),
    cancel_reason text,
    reminder_sent_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_trial_passes_status
        CHECK (status IN ('pending_payment', 'active', 'used_up', 'expired', 'cancelled')),
    CONSTRAINT ck_trial_passes_service CHECK (service IN ('mbs', 'pt', 'class')),
    CONSTRAINT ck_trial_passes_mode CHECK (mode IN ('sessions', 'days')),
    CONSTRAINT ck_trial_passes_units CHECK (
        units_used >= 0 AND (units_total IS NULL OR (units_total > 0 AND units_used <= units_total))),
    CONSTRAINT ck_trial_passes_mode_units CHECK (mode <> 'sessions' OR units_total IS NOT NULL),
    CONSTRAINT ck_trial_passes_mode_days CHECK (mode <> 'days' OR (days_total IS NOT NULL AND day_basis IS NOT NULL)),
    CONSTRAINT ck_trial_passes_paid CHECK (price_gross >= 0 AND (price_gross = 0 OR order_id IS NOT NULL)),
    CONSTRAINT ck_trial_passes_cancel CHECK ((status = 'cancelled') = (cancelled_at IS NOT NULL)),
    CONSTRAINT ck_trial_passes_cancel_reason CHECK (status <> 'cancelled' OR cancel_reason IS NOT NULL)
);
CREATE UNIQUE INDEX IF NOT EXISTS ux_trial_passes_code ON public.trial_passes (tenant_id, code);
-- Một dòng đơn sinh đúng một vé: bấm lại lệnh thu tiền không cấp thêm vé.
CREATE UNIQUE INDEX IF NOT EXISTS ux_trial_passes_order_item
    ON public.trial_passes (tenant_id, order_item_id) WHERE order_item_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS ix_trial_passes_customer
    ON public.trial_passes (tenant_id, customer_id, product_id, status);
CREATE INDEX IF NOT EXISTS ix_trial_passes_lead ON public.trial_passes (tenant_id, lead_id);
CREATE INDEX IF NOT EXISTS ix_trial_passes_open
    ON public.trial_passes (tenant_id, status, valid_to) WHERE status IN ('active', 'pending_payment');

-- Mỗi lần dùng vé: vào cửa (vé MBS) hoặc hoàn thành buổi thử (vé PT / lớp).
-- units_deducted = 0 khi vào lại cùng ngày cùng CLB (BR-80) hoặc vé theo thời hạn.
CREATE TABLE IF NOT EXISTS public.trial_pass_uses (
    id bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    tenant_id bigint NOT NULL REFERENCES public.tenants (id),
    trial_pass_id bigint NOT NULL REFERENCES public.trial_passes (id),
    branch_id bigint NOT NULL REFERENCES public.branches (id),
    use_kind varchar(20) NOT NULL,
    booking_id bigint REFERENCES public.bookings (id),
    units_deducted integer NOT NULL DEFAULT 0,
    used_at timestamptz NOT NULL DEFAULT now(),
    used_by bigint NOT NULL REFERENCES public.users (id),
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_trial_pass_uses_kind CHECK (use_kind IN ('checkin', 'session')),
    CONSTRAINT ck_trial_pass_uses_units CHECK (units_deducted IN (0, 1)),
    CONSTRAINT ck_trial_pass_uses_booking CHECK (use_kind <> 'session' OR booking_id IS NOT NULL)
);
CREATE INDEX IF NOT EXISTS ix_trial_pass_uses_pass ON public.trial_pass_uses (tenant_id, trial_pass_id, used_at);
-- Một buổi thử chỉ trừ vé một lần.
CREATE UNIQUE INDEX IF NOT EXISTS ux_trial_pass_uses_booking
    ON public.trial_pass_uses (tenant_id, booking_id) WHERE booking_id IS NOT NULL;

-- Buổi thử có lịch đặt bằng vé PT / lớp.
ALTER TABLE public.bookings ADD COLUMN IF NOT EXISTS trial_pass_id bigint REFERENCES public.trial_passes (id);

-- RLS: cùng chính sách tenant_isolation như mọi bảng tenant khác (V0_1, V23).
DO $$
DECLARE t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['trial_passes', 'trial_pass_uses'] LOOP
        EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE public.%I FORCE ROW LEVEL SECURITY', t);
        IF NOT EXISTS (SELECT 1 FROM pg_policy WHERE polrelid = format('public.%I', t)::regclass
                                                   AND polname = 'tenant_isolation') THEN
            EXECUTE format($p$
                CREATE POLICY tenant_isolation ON public.%1$I
                    USING (tenant_id = public.crm_current_tenant_id()
                           AND EXISTS (SELECT 1 FROM public.tenants z WHERE z.id = tenant_id AND z.status = 'active'))
                    WITH CHECK (tenant_id = public.crm_current_tenant_id()
                                AND EXISTS (SELECT 1 FROM public.tenants z WHERE z.id = tenant_id AND z.status = 'active'))
                $p$, t);
        END IF;
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'crm_app') THEN
            EXECUTE format('GRANT SELECT, INSERT, UPDATE ON public.%I TO crm_app', t);
        END IF;
    END LOOP;
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'crm_app') THEN
        GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO crm_app;
    END IF;
END $$;

-- ═══════════════════ 5. Mã quyền ═══════════════════

-- CRM-08 cần TRIAL_CREATE. Cấp cho vai trò là việc của script grant (tools/), như các mã khác;
-- trong lúc chưa cấp, người có LEAD_CREATE vẫn cấp được vé (cùng quyền với "Đặt tập thử").
INSERT INTO permissions (code, description, created_at, updated_at) VALUES
  ('TRIAL_CREATE', 'Cấp vé trải nghiệm, đặt buổi thử', now(), now())
ON CONFLICT (code) DO NOTHING;
