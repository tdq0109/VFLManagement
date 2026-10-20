-- V33 — Lead "Bán thêm" và chống trùng lead theo CLB + loại nhu cầu (SRS v1.0, GĐ 1, 13/10/2026)
--
--  RV-Q26  Khách đã là hội viên mua thêm → Lead loại "Bán thêm": opportunity_type = 'upsell'.
--          Trước đây màn Lead gắn 'renewal' cho mọi khách là hội viên, nhưng ck_v2_lead_source
--          (V0) bắt 'renewal' phải có source_membership_id — lệnh tạo lead cho hội viên vì thế hỏng
--          trên DB dựng từ repo. 'renewal' giờ chỉ còn cho Lead gia hạn sinh từ gói (REN-02).
--
--  SRS 6.4 Một khách được nhiều Lead mở nếu KHÁC loại nhu cầu (RV-Q19) — điều kiện tạo Lead là
--          "không trùng Lead đang mở cùng loại nhu cầu tại CLB". Loại nhu cầu của Lead là
--          dịch vụ quan tâm (interested_service_id → service_types); chưa chọn = một nhóm "chưa rõ".
--
-- Index duy nhất chỉ được tạo khi dữ liệu hiện có không vi phạm. Có vi phạm thì migration vẫn
-- chạy xong, ghi NOTICE và để backend chặn (LeadCommandService) — không tự đóng lead của ai.
-- Chạy lại được.

-- 1. Loại cơ hội: thêm 'upsell'. Bỏ hai CHECK, sửa dữ liệu, rồi thêm lại.
ALTER TABLE public.leads DROP CONSTRAINT IF EXISTS ck_v2_lead_type;
ALTER TABLE public.leads DROP CONSTRAINT IF EXISTS ck_v2_lead_source;

-- DB gốc (Supabase) có thể thiếu ck_v2_lead_source nên còn lead 'renewal' không có gói nguồn:
-- đó là lead của khách hội viên do màn Lead tạo — đúng nghĩa là Bán thêm.
UPDATE public.leads SET opportunity_type = 'upsell'
 WHERE opportunity_type IN ('renewal', 'upgrade', 'extension') AND source_membership_id IS NULL;

ALTER TABLE public.leads ADD CONSTRAINT ck_v2_lead_type
  CHECK (opportunity_type IN ('new_sale', 'renewal', 'upgrade', 'extension', 'upsell'));
-- renewal / upgrade / extension cần gói nguồn; new_sale và upsell thì không.
ALTER TABLE public.leads ADD CONSTRAINT ck_v2_lead_source
  CHECK (opportunity_type IN ('new_sale', 'upsell') OR source_membership_id IS NOT NULL);

-- 2. Một Lead mở cho mỗi (khách, CLB, loại nhu cầu).
DROP INDEX IF EXISTS public.ux_leads_one_open_per_customer;

DO $$
DECLARE so_trung bigint;
BEGIN
  IF EXISTS (SELECT 1 FROM pg_class WHERE relname = 'ux_leads_open_per_need' AND relkind = 'i') THEN
    RETURN;
  END IF;
  SELECT count(*) INTO so_trung FROM (
    SELECT 1 FROM public.leads
     WHERE stage NOT IN ('won', 'lost')
     GROUP BY tenant_id, customer_id, coalesce(branch_id, 0), coalesce(interested_service_id, 0)
    HAVING count(*) > 1) x;
  IF so_trung = 0 THEN
    CREATE UNIQUE INDEX ux_leads_open_per_need ON public.leads
      (tenant_id, customer_id, coalesce(branch_id, 0), coalesce(interested_service_id, 0))
      WHERE stage NOT IN ('won', 'lost');
  ELSE
    RAISE NOTICE 'V33: % nhóm (khách, CLB, nhu cầu) đang có hơn một lead mở — chưa tạo ux_leads_open_per_need; backend vẫn chặn lead trùng mới.', so_trung;
  END IF;
END $$;

COMMENT ON COLUMN public.leads.opportunity_type IS
  'new_sale Mua mới · upsell Bán thêm (khách đang là hội viên, RV-Q26) · renewal Gia hạn (có gói nguồn, REN-02) · upgrade · extension';
