-- V6: schema còn thiếu của nhánh tdq0109 (INT-01.10).
--
-- ════════════════════════════════════════════════════════════════════
-- Vì sao có file này
-- ════════════════════════════════════════════════════════════════════
--
-- Nhánh `tdq0109` thêm entity Promotion / PromotionProduct / Voucher* và nhiều cột mới trên
-- products, product_versions, customers, leads, club_visits, bookings, order_items — nhưng
-- delta của nhánh KHÔNG có migration nào. Ứng dụng chạy với `ddl-auto=validate`, nên sau khi
-- nhập nhánh, context không khởi động được:
--
--   Schema validation: missing column [trial_session_no] in table [bookings]
--
-- File này bù đúng phần đó. Additive: chỉ ADD COLUMN / CREATE TABLE / CREATE INDEX, không
-- sửa file migration đã áp dụng, không đổi `ddl-auto`, không DROP cột nào đang có dữ liệu.
-- Chạy được trên cả DB trống (sau V0 → V5) lẫn DB test đã có dữ liệu mẫu.
--
-- ════════════════════════════════════════════════════════════════════
-- Những chỗ CỐ Ý không làm theo nhánh tdq0109
-- ════════════════════════════════════════════════════════════════════
--
-- 1. KHÔNG tạo `ux_customers_tenant_phone`.
--    `ProblemDetailsHandler` của nhánh có sẵn thông điệp "Số điện thoại đã thuộc khách khác"
--    cho tên ràng buộc đó, nghĩa là nhánh giả định số điện thoại unique theo tenant. Comment
--    trên chính bảng nói ngược lại — `COMMENT ON TABLE public.customers ... 'Không unique số
--    điện thoại vì có thể dùng chung trong gia đình'` (V0_1 dòng 467) — và nghiệp vụ Family
--    dựa vào đúng điều đó. Không tạo index; thông điệp kia thành nhánh chết vô hại.
--
-- 2. `leads.branch_id` GIỮ NOT NULL.
--    `LeadActorResolver` của nhánh có đường xử lý `branchId == null` và coi lead không CLB là
--    ai cũng thấy trong tenant. Đó là một quyết định phân quyền, không phải chi tiết kỹ thuật,
--    và chưa ai chốt. Giữ NOT NULL thì mọi lead luôn có phạm vi CLB xác định. Ghi ở
--    CRM_Implementation_Decisions_HopDong_KhuyenMai.md (D-INT-02).
--
-- 3. `payments.direction` GIỮ bộ giá trị ('receipt','refund').
--    Nhánh đổi default của entity sang 'inbound', vi phạm `ck_payments_1` sẵn có và lệch với
--    toàn bộ code tài chính hiện tại. Sửa ở entity (Payment.java), không nới ràng buộc DB.
--
-- 4. Voucher CHỈ được tạo bảng, KHÔNG được nối vào đường giảm giá hợp đồng.
--    Trần 30% của hợp đồng là trần TỔNG. Một nguồn giảm thứ hai đi vòng qua voucher sẽ phá
--    trần đó. Xem D09 trong decision log: Phase 1 chỉ một nguồn giảm mỗi hợp đồng.

SET search_path = public, pg_catalog;

-- ════════════════════════════════════════════════════════════════════
-- 1. products — mô tả, hình thức tập, nhóm PT
-- ════════════════════════════════════════════════════════════════════

ALTER TABLE public.products ADD COLUMN IF NOT EXISTS description   text;
ALTER TABLE public.products ADD COLUMN IF NOT EXISTS training_mode varchar(20);
ALTER TABLE public.products ADD COLUMN IF NOT EXISTS pt_group      varchar(20);

-- ════════════════════════════════════════════════════════════════════
-- 2. product_versions — giá sàn, trần giảm của riêng sản phẩm, thời lượng buổi
-- ════════════════════════════════════════════════════════════════════
--
-- `max_discount_rate` là trần của MỘT sản phẩm, KHÔNG phải trần 30% của hợp đồng. Hai thứ
-- khác nhau và phải kiểm cả hai: một chương trình hợp lệ theo sản phẩm vẫn có thể vượt trần
-- tổng hợp đồng. Xem ContractPricingService.

ALTER TABLE public.product_versions
  ADD COLUMN IF NOT EXISTS floor_price_gross           numeric(18,2),
  ADD COLUMN IF NOT EXISTS max_discount_rate           numeric(5,4),
  ADD COLUMN IF NOT EXISTS session_minutes             integer,
  ADD COLUMN IF NOT EXISTS purchase_limit_per_customer integer,
  ADD COLUMN IF NOT EXISTS eligibility_note            text;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.product_versions'::regclass
                   AND conname = 'ck_product_versions_floor_price') THEN
    ALTER TABLE public.product_versions ADD CONSTRAINT ck_product_versions_floor_price
      CHECK (floor_price_gross IS NULL
             OR (floor_price_gross >= 0 AND floor_price_gross <= list_price_gross));
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.product_versions'::regclass
                   AND conname = 'ck_product_versions_max_discount_rate') THEN
    ALTER TABLE public.product_versions ADD CONSTRAINT ck_product_versions_max_discount_rate
      CHECK (max_discount_rate IS NULL OR (max_discount_rate >= 0 AND max_discount_rate <= 1));
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.product_versions'::regclass
                   AND conname = 'ck_product_versions_session_minutes') THEN
    ALTER TABLE public.product_versions ADD CONSTRAINT ck_product_versions_session_minutes
      CHECK (session_minutes IS NULL OR session_minutes > 0);
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.product_versions'::regclass
                   AND conname = 'ck_product_versions_purchase_limit') THEN
    ALTER TABLE public.product_versions ADD CONSTRAINT ck_product_versions_purchase_limit
      CHECK (purchase_limit_per_customer IS NULL OR purchase_limit_per_customer > 0);
  END IF;
END $$;

-- ════════════════════════════════════════════════════════════════════
-- 3. customers — mã sinh bằng sequence, cờ có số điện thoại, kênh Facebook
-- ════════════════════════════════════════════════════════════════════
--
-- `customer_code` trước đây do ứng dụng sinh bằng `MAX(CAST(SUBSTRING(code,5) AS int)) + 1`.
-- Không có khoá nào chặn hai request đồng thời đọc cùng một giá trị, nên hai khách tạo cùng
-- lúc nhận cùng mã. Sequence thì không có cửa đó. Entity đã khai `insertable = false,
-- updatable = false` cho cột này, tức là DB chịu trách nhiệm sinh.

CREATE SEQUENCE IF NOT EXISTS public.customer_code_seq AS bigint START WITH 1 INCREMENT BY 1;

-- Sequence phải bắt đầu TRÊN mã lớn nhất đang có, nếu không bản ghi mới đụng dữ liệu cũ.
-- `setval` gọi mỗi lần chạy migration là an toàn vì nó chỉ đẩy lên, không kéo xuống
-- (GREATEST giữ giá trị hiện tại nếu đang cao hơn).
DO $$
DECLARE max_seq bigint;
BEGIN
  SELECT COALESCE(MAX(NULLIF(regexp_replace(customer_code, '^\D*', ''), '')::bigint), 0)
    INTO max_seq
    FROM public.customers
   WHERE customer_code ~ '^\D*\d+$';
  PERFORM setval('public.customer_code_seq',
                 GREATEST(max_seq, last_value), true)
     FROM public.customer_code_seq;
END $$;

ALTER TABLE public.customers
  ALTER COLUMN customer_code
  SET DEFAULT 'CUS-' || lpad(nextval('public.customer_code_seq')::text, 4, '0');

-- Mã khách phải là duy nhất trong tenant, nếu không sequence chỉ là ảo giác an toàn.
CREATE UNIQUE INDEX IF NOT EXISTS ux_customers_tenant_code
  ON public.customers (tenant_id, customer_code);

-- Cột sinh: đúng một nguồn sự thật cho "khách này có số điện thoại chưa". Bộ lọc của màn
-- Lead đọc nó, và một cột thường sẽ lệch với `phone` ngay lần cập nhật đầu tiên.
ALTER TABLE public.customers
  ADD COLUMN IF NOT EXISTS has_phone boolean
  GENERATED ALWAYS AS (phone IS NOT NULL AND btrim(phone) <> '') STORED;

ALTER TABLE public.customers ADD COLUMN IF NOT EXISTS facebook_url  varchar(500);
ALTER TABLE public.customers ADD COLUMN IF NOT EXISTS facebook_psid varchar(100);

-- PSID là định danh do Facebook cấp, duy nhất theo tenant. Partial index: nhiều khách chưa
-- có PSID là chuyện thường, và NULL không được coi là trùng nhau.
CREATE UNIQUE INDEX IF NOT EXISTS ux_customers_tenant_facebook_psid
  ON public.customers (tenant_id, facebook_psid)
  WHERE facebook_psid IS NOT NULL;

-- ════════════════════════════════════════════════════════════════════
-- 4. leads — ghi chú nhu cầu và bộ bước mới của màn Lead
-- ════════════════════════════════════════════════════════════════════
--
-- `LeadFlow` / `LeadCommandService` của nhánh dùng các bước `caring`, `booked`, `trial_club`,
-- `trial_pt`. `ck_leads_1` hiện tại KHÔNG cho phép chúng, nên mọi lệnh chuyển bước của màn
-- Lead mới sẽ bị DB từ chối. Đây là điểm chặn không nằm trong báo cáo review.
--
-- Hợp nhất hai bộ từ vựng thay vì thay thế: dữ liệu cũ mang bước cũ vẫn phải hợp lệ.

ALTER TABLE public.leads ADD COLUMN IF NOT EXISTS need_note text;

DO $$ BEGIN
  IF EXISTS (SELECT 1 FROM pg_constraint
             WHERE conrelid = 'public.leads'::regclass AND conname = 'ck_leads_1') THEN
    ALTER TABLE public.leads DROP CONSTRAINT ck_leads_1;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.leads'::regclass AND conname = 'ck_leads_stage') THEN
    ALTER TABLE public.leads ADD CONSTRAINT ck_leads_stage CHECK (stage IN (
      -- bộ cũ (V0)
      'new','contacted','appointment','visited','trial','consulting','won','lost',
      -- bộ của màn Lead nhánh tdq0109
      'caring','booked','trial_club','trial_pt'));
  END IF;
END $$;

-- ════════════════════════════════════════════════════════════════════
-- 5. club_visits — người tạo phiếu đến CLB
-- ════════════════════════════════════════════════════════════════════

ALTER TABLE public.club_visits ADD COLUMN IF NOT EXISTS created_by bigint;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.club_visits'::regclass
                   AND conname = 'fk_club_visits_created_by') THEN
    ALTER TABLE public.club_visits ADD CONSTRAINT fk_club_visits_created_by
      FOREIGN KEY (tenant_id, created_by) REFERENCES public.users (tenant_id, id);
  END IF;
END $$;

-- ════════════════════════════════════════════════════════════════════
-- 6. bookings — số thứ tự buổi tập thử
-- ════════════════════════════════════════════════════════════════════

ALTER TABLE public.bookings ADD COLUMN IF NOT EXISTS trial_session_no smallint;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.bookings'::regclass
                   AND conname = 'ck_bookings_trial_session_no') THEN
    ALTER TABLE public.bookings ADD CONSTRAINT ck_bookings_trial_session_no
      CHECK (trial_session_no IS NULL OR (is_trial AND trial_session_no > 0));
  END IF;
END $$;

-- Một lead không có hai buổi tập thử cùng số thứ tự. Tên khớp thông điệp đã có trong
-- ProblemDetailsHandler ("Lead đã có buổi tập thử với số thứ tự này").
CREATE UNIQUE INDEX IF NOT EXISTS ux_bookings_lead_trial_session
  ON public.bookings (tenant_id, lead_id, trial_session_no)
  WHERE lead_id IS NOT NULL AND trial_session_no IS NOT NULL;

-- ════════════════════════════════════════════════════════════════════
-- 7. order_items — loại bán của từng dòng
-- ════════════════════════════════════════════════════════════════════
--
-- Dòng cũ không biết mình thuộc loại nào; 'new' là giá trị đúng cho dữ liệu lịch sử vì
-- trước đây hệ thống chỉ có bán mới. DEFAULT giữ lại để dòng do SQL tay chèn vẫn hợp lệ.

ALTER TABLE public.order_items
  ADD COLUMN IF NOT EXISTS sale_type varchar(20) NOT NULL DEFAULT 'new';

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.order_items'::regclass
                   AND conname = 'ck_order_items_sale_type') THEN
    ALTER TABLE public.order_items ADD CONSTRAINT ck_order_items_sale_type
      CHECK (sale_type IN ('new','renew','upgrade','extend','transfer'));
  END IF;
END $$;

-- ════════════════════════════════════════════════════════════════════
-- 8. promotions / promotion_products
-- ════════════════════════════════════════════════════════════════════
--
-- Khoảng hiệu lực là NGÀY, không phải timestamp: `[starts_on, ends_on]` bao gồm cả ngày cuối
-- theo múi giờ CLB. Quy ước nửa mở `[from, until)` dùng cho khoảng thời gian có giờ (bảo lưu,
-- hiệu lực gói), không dùng ở đây. Ghi rõ để không ai phải đoán từ tên cột.

CREATE TABLE IF NOT EXISTS public.promotions (
  id             bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  tenant_id      bigint       NOT NULL,
  code           varchar(40)  NOT NULL,
  name           varchar(150) NOT NULL,
  discount_kind  varchar(20)  NOT NULL,
  discount_value numeric(18,4) NOT NULL,
  starts_on      date         NOT NULL,
  ends_on        date         NOT NULL,
  is_active      boolean      NOT NULL DEFAULT true,
  created_at     timestamptz  NOT NULL DEFAULT now(),
  updated_at     timestamptz  NOT NULL DEFAULT now(),
  -- TỪ VỰNG: 'percent' | 'amount'.
  --
  -- CRM_Phan_tich_HoiVien_HopDong_v2.md §4.1 gọi hai kiểu này là 'percentage' và
  -- 'fixed_amount', với phần trăm lưu 0..1. Code đang chạy (SanPhamCommandService dòng 423,
  -- SanPhamFlow.KmDangChay.giaSauGiam) và frontend (features/san-pham/types.ts) dùng
  -- 'percent'/'amount' với phần trăm 0..100. Schema theo IMPLEMENTATION, không theo tài liệu:
  -- đổi enum để khớp một tài liệu sẽ phải sửa cả FE, DTO và CRUD khuyến mãi đang hoạt động.
  -- Bảng ánh xạ nằm ở CRM_Implementation_Decisions_HopDong_KhuyenMai.md (D-SPEC-03).
  CONSTRAINT ck_promotions_kind  CHECK (discount_kind IN ('percent','amount')),
  CONSTRAINT ck_promotions_range CHECK (ends_on >= starts_on),
  -- percent: 0 < v <= 100. Nhánh tdq0109 chỉ chặn > 100 ở tầng nhập liệu; ràng buộc này là
  -- nơi một giá trị lọt qua đường khác bị dừng lại.
  CONSTRAINT ck_promotions_value CHECK (
    (discount_kind = 'percent' AND discount_value > 0 AND discount_value <= 100)
    OR (discount_kind = 'amount' AND discount_value > 0)
  )
);

CREATE UNIQUE INDEX IF NOT EXISTS ux_promotions_tenant_id   ON public.promotions (tenant_id, id);
CREATE UNIQUE INDEX IF NOT EXISTS ux_promotions_tenant_code ON public.promotions (tenant_id, code);
CREATE INDEX        IF NOT EXISTS ix_promotions_active      ON public.promotions (tenant_id, is_active, starts_on, ends_on);

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.promotions'::regclass AND conname = 'fk_promotions_tenant') THEN
    ALTER TABLE public.promotions ADD CONSTRAINT fk_promotions_tenant
      FOREIGN KEY (tenant_id) REFERENCES public.tenants (id);
  END IF;
END $$;

CREATE TABLE IF NOT EXISTS public.promotion_products (
  id           bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  tenant_id    bigint      NOT NULL,
  promotion_id bigint      NOT NULL,
  product_id   bigint      NOT NULL,
  created_at   timestamptz NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX IF NOT EXISTS ux_promotion_products_tenant_id
  ON public.promotion_products (tenant_id, id);
CREATE UNIQUE INDEX IF NOT EXISTS ux_promotion_products_pair
  ON public.promotion_products (tenant_id, promotion_id, product_id);
CREATE INDEX IF NOT EXISTS ix_promotion_products_product
  ON public.promotion_products (tenant_id, product_id);

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.promotion_products'::regclass
                   AND conname = 'fk_promotion_products_promotion') THEN
    ALTER TABLE public.promotion_products ADD CONSTRAINT fk_promotion_products_promotion
      FOREIGN KEY (tenant_id, promotion_id) REFERENCES public.promotions (tenant_id, id) ON DELETE CASCADE;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.promotion_products'::regclass
                   AND conname = 'fk_promotion_products_product') THEN
    ALTER TABLE public.promotion_products ADD CONSTRAINT fk_promotion_products_product
      FOREIGN KEY (tenant_id, product_id) REFERENCES public.products (tenant_id, id);
  END IF;
END $$;

-- ════════════════════════════════════════════════════════════════════
-- 9. voucher_campaigns / vouchers / voucher_campaign_products / voucher_redemptions
-- ════════════════════════════════════════════════════════════════════
--
-- Bảng được tạo để entity của nhánh validate được và dữ liệu voucher đã nhập không mất. Việc
-- NỐI voucher vào tính tiền hợp đồng là quyết định nghiệp vụ riêng, chưa chốt (D09) — xem
-- ghi chú số 4 ở đầu file.

CREATE TABLE IF NOT EXISTS public.voucher_campaigns (
  id                       bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  tenant_id                bigint       NOT NULL,
  code                     varchar(40)  NOT NULL,
  name                     varchar(150) NOT NULL,
  kind                     varchar(20)  NOT NULL,
  benefit_kind             varchar(20)  NOT NULL,
  discount_amount          numeric(18,2),
  discount_rate            numeric(5,4),
  max_discount_amount      numeric(18,2),
  bonus_sessions           integer,
  bonus_months             integer,
  bonus_days               integer,
  starts_on                date         NOT NULL,
  ends_on                  date         NOT NULL,
  min_order_amount         numeric(18,2),
  usage_limit_total        integer,
  usage_limit_per_customer integer,
  allow_below_floor        boolean      NOT NULL DEFAULT false,
  is_active                boolean      NOT NULL DEFAULT true,
  created_at               timestamptz  NOT NULL DEFAULT now(),
  updated_at               timestamptz  NOT NULL DEFAULT now(),
  CONSTRAINT ck_voucher_campaigns_range  CHECK (ends_on >= starts_on),
  CONSTRAINT ck_voucher_campaigns_rate   CHECK (discount_rate IS NULL OR (discount_rate >= 0 AND discount_rate <= 1)),
  CONSTRAINT ck_voucher_campaigns_amount CHECK (
    (discount_amount     IS NULL OR discount_amount     >= 0)
    AND (max_discount_amount IS NULL OR max_discount_amount >= 0)
    AND (min_order_amount    IS NULL OR min_order_amount    >= 0)),
  CONSTRAINT ck_voucher_campaigns_bonus  CHECK (
    (bonus_sessions IS NULL OR bonus_sessions >= 0)
    AND (bonus_months IS NULL OR bonus_months >= 0)
    AND (bonus_days   IS NULL OR bonus_days   >= 0)),
  CONSTRAINT ck_voucher_campaigns_limits CHECK (
    (usage_limit_total        IS NULL OR usage_limit_total        > 0)
    AND (usage_limit_per_customer IS NULL OR usage_limit_per_customer > 0))
);

CREATE UNIQUE INDEX IF NOT EXISTS ux_voucher_campaigns_tenant_id   ON public.voucher_campaigns (tenant_id, id);
CREATE UNIQUE INDEX IF NOT EXISTS ux_voucher_campaigns_tenant_code ON public.voucher_campaigns (tenant_id, code);

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.voucher_campaigns'::regclass
                   AND conname = 'fk_voucher_campaigns_tenant') THEN
    ALTER TABLE public.voucher_campaigns ADD CONSTRAINT fk_voucher_campaigns_tenant
      FOREIGN KEY (tenant_id) REFERENCES public.tenants (id);
  END IF;
END $$;

CREATE TABLE IF NOT EXISTS public.vouchers (
  id            bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  tenant_id     bigint      NOT NULL,
  campaign_id   bigint      NOT NULL,
  code          varchar(40) NOT NULL,
  customer_id   bigint,
  status        varchar(20) NOT NULL DEFAULT 'issued',
  issued_at     timestamptz NOT NULL DEFAULT now(),
  issued_by     bigint,
  used_at       timestamptz,
  revoked_at    timestamptz,
  revoked_by    bigint,
  revoke_reason text,
  created_at    timestamptz NOT NULL DEFAULT now(),
  updated_at    timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT ck_vouchers_status  CHECK (status IN ('issued','used','revoked','expired')),
  CONSTRAINT ck_vouchers_used    CHECK ((status = 'used')    = (used_at    IS NOT NULL)),
  CONSTRAINT ck_vouchers_revoked CHECK ((status = 'revoked') = (revoked_at IS NOT NULL))
);

CREATE UNIQUE INDEX IF NOT EXISTS ux_vouchers_tenant_id   ON public.vouchers (tenant_id, id);
CREATE UNIQUE INDEX IF NOT EXISTS ux_vouchers_tenant_code ON public.vouchers (tenant_id, code);
CREATE INDEX        IF NOT EXISTS ix_vouchers_campaign    ON public.vouchers (tenant_id, campaign_id, status);

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.vouchers'::regclass AND conname = 'fk_vouchers_campaign') THEN
    ALTER TABLE public.vouchers ADD CONSTRAINT fk_vouchers_campaign
      FOREIGN KEY (tenant_id, campaign_id) REFERENCES public.voucher_campaigns (tenant_id, id);
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.vouchers'::regclass AND conname = 'fk_vouchers_customer') THEN
    ALTER TABLE public.vouchers ADD CONSTRAINT fk_vouchers_customer
      FOREIGN KEY (tenant_id, customer_id) REFERENCES public.customers (tenant_id, id);
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.vouchers'::regclass AND conname = 'fk_vouchers_issued_by') THEN
    ALTER TABLE public.vouchers ADD CONSTRAINT fk_vouchers_issued_by
      FOREIGN KEY (tenant_id, issued_by) REFERENCES public.users (tenant_id, id);
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.vouchers'::regclass AND conname = 'fk_vouchers_revoked_by') THEN
    ALTER TABLE public.vouchers ADD CONSTRAINT fk_vouchers_revoked_by
      FOREIGN KEY (tenant_id, revoked_by) REFERENCES public.users (tenant_id, id);
  END IF;
END $$;

CREATE TABLE IF NOT EXISTS public.voucher_campaign_products (
  id          bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  tenant_id   bigint      NOT NULL,
  campaign_id bigint      NOT NULL,
  product_id  bigint      NOT NULL,
  created_at  timestamptz NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX IF NOT EXISTS ux_voucher_campaign_products_tenant_id
  ON public.voucher_campaign_products (tenant_id, id);
CREATE UNIQUE INDEX IF NOT EXISTS ux_voucher_campaign_products_pair
  ON public.voucher_campaign_products (tenant_id, campaign_id, product_id);

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.voucher_campaign_products'::regclass
                   AND conname = 'fk_vcp_campaign') THEN
    ALTER TABLE public.voucher_campaign_products ADD CONSTRAINT fk_vcp_campaign
      FOREIGN KEY (tenant_id, campaign_id) REFERENCES public.voucher_campaigns (tenant_id, id) ON DELETE CASCADE;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.voucher_campaign_products'::regclass
                   AND conname = 'fk_vcp_product') THEN
    ALTER TABLE public.voucher_campaign_products ADD CONSTRAINT fk_vcp_product
      FOREIGN KEY (tenant_id, product_id) REFERENCES public.products (tenant_id, id);
  END IF;
END $$;

CREATE TABLE IF NOT EXISTS public.voucher_redemptions (
  id              bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  tenant_id       bigint        NOT NULL,
  campaign_id     bigint        NOT NULL,
  voucher_id      bigint,
  customer_id     bigint,
  order_id        bigint,
  discount_amount numeric(18,2) NOT NULL DEFAULT 0,
  bonus_sessions  integer,
  bonus_months    integer,
  bonus_days      integer,
  below_floor     boolean       NOT NULL DEFAULT false,
  approved_by     bigint,
  redeemed_at     timestamptz   NOT NULL DEFAULT now(),
  redeemed_by     bigint,
  CONSTRAINT ck_voucher_redemptions_amount CHECK (discount_amount >= 0),
  -- Vượt giá sàn phải có người duyệt cụ thể, không phải một cờ boolean tự bật.
  CONSTRAINT ck_voucher_redemptions_below_floor CHECK (below_floor = false OR approved_by IS NOT NULL)
);

CREATE UNIQUE INDEX IF NOT EXISTS ux_voucher_redemptions_tenant_id
  ON public.voucher_redemptions (tenant_id, id);
-- Một voucher chỉ được dùng một lần.
CREATE UNIQUE INDEX IF NOT EXISTS ux_voucher_redemptions_voucher
  ON public.voucher_redemptions (tenant_id, voucher_id)
  WHERE voucher_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS ix_voucher_redemptions_order
  ON public.voucher_redemptions (tenant_id, order_id);

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.voucher_redemptions'::regclass AND conname = 'fk_vr_campaign') THEN
    ALTER TABLE public.voucher_redemptions ADD CONSTRAINT fk_vr_campaign
      FOREIGN KEY (tenant_id, campaign_id) REFERENCES public.voucher_campaigns (tenant_id, id);
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.voucher_redemptions'::regclass AND conname = 'fk_vr_voucher') THEN
    ALTER TABLE public.voucher_redemptions ADD CONSTRAINT fk_vr_voucher
      FOREIGN KEY (tenant_id, voucher_id) REFERENCES public.vouchers (tenant_id, id);
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.voucher_redemptions'::regclass AND conname = 'fk_vr_customer') THEN
    ALTER TABLE public.voucher_redemptions ADD CONSTRAINT fk_vr_customer
      FOREIGN KEY (tenant_id, customer_id) REFERENCES public.customers (tenant_id, id);
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.voucher_redemptions'::regclass AND conname = 'fk_vr_order') THEN
    ALTER TABLE public.voucher_redemptions ADD CONSTRAINT fk_vr_order
      FOREIGN KEY (tenant_id, order_id) REFERENCES public.orders (tenant_id, id);
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.voucher_redemptions'::regclass AND conname = 'fk_vr_approved_by') THEN
    ALTER TABLE public.voucher_redemptions ADD CONSTRAINT fk_vr_approved_by
      FOREIGN KEY (tenant_id, approved_by) REFERENCES public.users (tenant_id, id);
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.voucher_redemptions'::regclass AND conname = 'fk_vr_redeemed_by') THEN
    ALTER TABLE public.voucher_redemptions ADD CONSTRAINT fk_vr_redeemed_by
      FOREIGN KEY (tenant_id, redeemed_by) REFERENCES public.users (tenant_id, id);
  END IF;
END $$;

-- ════════════════════════════════════════════════════════════════════
-- 10. RLS, trigger bất biến tenant và quyền cho crm_app
-- ════════════════════════════════════════════════════════════════════
--
-- Cùng khuôn với SECTION B (V0.1): ENABLE + FORCE + policy `tenant_isolation` + trigger
-- `crm_guard_identity`. Bảng mới mà quên bước này là bảng đọc được xuyên tenant — RowLevel-
-- SecurityIT kiểm đúng điều đó.
--
-- `voucher_redemptions` là sổ ghi nhận đã dùng: append-only, sửa bằng bản ghi mới.

DO $$
DECLARE t text;
BEGIN
  FOREACH t IN ARRAY ARRAY['promotions','promotion_products','voucher_campaigns','vouchers',
                           'voucher_campaign_products','voucher_redemptions'] LOOP
    EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY', t);
    EXECUTE format('ALTER TABLE public.%I FORCE ROW LEVEL SECURITY', t);
    IF NOT EXISTS (SELECT 1 FROM pg_policies
                   WHERE schemaname = 'public' AND tablename = t AND policyname = 'tenant_isolation') THEN
      EXECUTE format(
        'CREATE POLICY tenant_isolation ON public.%I '
        'USING (tenant_id = public.crm_current_tenant_id() AND EXISTS (SELECT 1 FROM public.tenants z WHERE z.id=tenant_id AND z.status=''active'')) '
        'WITH CHECK (tenant_id = public.crm_current_tenant_id() AND EXISTS (SELECT 1 FROM public.tenants z WHERE z.id=tenant_id AND z.status=''active''))', t);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_trigger
                   WHERE tgrelid = format('public.%I', t)::regclass AND tgname = 'tenant_identity_immutable') THEN
      EXECUTE format('CREATE TRIGGER tenant_identity_immutable BEFORE UPDATE ON public.%I '
                     'FOR EACH ROW EXECUTE FUNCTION public.crm_guard_identity()', t);
    END IF;
    EXECUTE format('GRANT SELECT, INSERT, UPDATE ON public.%I TO crm_app', t);
  END LOOP;
END $$;

REVOKE UPDATE ON public.voucher_redemptions FROM crm_app;

DO $$
DECLARE r record;
BEGIN
  FOR r IN SELECT pg_get_serial_sequence('public.' || t, 'id') seq
             FROM unnest(ARRAY['promotions','promotion_products','voucher_campaigns','vouchers',
                               'voucher_campaign_products','voucher_redemptions']) t LOOP
    IF r.seq IS NOT NULL THEN
      EXECUTE format('GRANT USAGE, SELECT ON SEQUENCE %s TO crm_app', r.seq);
    END IF;
  END LOOP;
END $$;

-- customer_code sinh bằng DEFAULT khi crm_app INSERT vào customers, nên crm_app phải dùng
-- được sequence. Thiếu dòng này thì mọi lần tạo khách hàng đổ lỗi "permission denied".
GRANT USAGE, SELECT ON SEQUENCE public.customer_code_seq TO crm_app;

COMMENT ON TABLE public.promotions IS
  'Chương trình khuyến mãi. discount_value: 0..100 khi discount_kind=percent, số tiền VND khi amount. Trần 30% của TỔNG hợp đồng kiểm ở ContractPricingService, không ở đây.';
COMMENT ON TABLE public.voucher_redemptions IS
  'Sổ ghi nhận voucher đã dùng. Append-only: sửa bằng bản ghi mới, crm_app không có UPDATE.';
