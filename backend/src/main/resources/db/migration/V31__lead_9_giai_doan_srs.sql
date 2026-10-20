-- V31 — Lead theo 9 giai đoạn của SRS v1.0 (quyết định số 8, ngày 13/10/2026).
--
-- SRS v1.0 mục 6.4 và CRM-10, BR-41:
--   Mới → Đã giao → Đang liên hệ → Đã hẹn → Đã đến CLB → Trải nghiệm → Đang tư vấn
--   → Thành công | Không thành công.
--
-- Giá trị lưu trong DB (dùng lại bộ từ vựng gốc của V0, thêm `assigned`):
--   new · assigned · contacted · appointment · visited · trial · consulting · won · lost
--
-- Bộ của màn Lead nhánh tdq0109 (caring, booked, trial_club, trial_pt) bị bỏ:
--   caring     → contacted  nếu đã có hoạt động gọi/nhắn/gặp hoặc đã từng có lịch hẹn
--              → assigned   nếu chưa liên hệ nhưng đã có sale phụ trách
--              → new        nếu chưa có cả hai
--   new        → assigned   nếu đã có sale phụ trách (SRS: giao sale là Mới → Đã giao)
--   booked     → appointment
--   trial_club → trial      Club hay PT giờ đọc từ buổi tập thử (sessions.session_kind)
--   trial_pt   → trial
--
-- Mỗi lead đổi giá trị ghi MỘT dòng lead_stage_history đánh dấu is_migration_snapshot.
-- Lịch sử cũ giữ nguyên (bảng chỉ được thêm), nên CHECK của lịch sử vẫn nhận bộ cũ.
--
-- Thêm hai trường của Lead theo CRM-10: giá trị dự kiến và ngày dự kiến chốt.
--
-- Chạy lại được: lần hai không còn lead nào mang giá trị cũ, các lệnh DDL đều có IF.

-- 1. Trường mới của Lead (CRM-10).
ALTER TABLE public.leads ADD COLUMN IF NOT EXISTS expected_value numeric(18,0);
ALTER TABLE public.leads ADD COLUMN IF NOT EXISTS expected_close_date date;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.leads'::regclass AND conname = 'ck_leads_expected_value') THEN
    ALTER TABLE public.leads ADD CONSTRAINT ck_leads_expected_value
      CHECK (expected_value IS NULL OR expected_value >= 0);
  END IF;
END $$;

COMMENT ON COLUMN public.leads.expected_value IS 'CRM-10: giá trị dự kiến (VND), sale nhập khi chuyển giai đoạn. NULL = chưa ước tính.';
COMMENT ON COLUMN public.leads.expected_close_date IS 'CRM-10: ngày dự kiến chốt. NULL = chưa ước tính.';

-- 2. Lịch sử: nhận thêm `assigned`; bộ cũ vẫn hợp lệ cho các dòng đã ghi.
ALTER TABLE public.lead_stage_history DROP CONSTRAINT IF EXISTS ck_lead_stage_history_to;
ALTER TABLE public.lead_stage_history DROP CONSTRAINT IF EXISTS ck_lead_stage_history_from;
ALTER TABLE public.lead_stage_history ADD CONSTRAINT ck_lead_stage_history_to CHECK (to_stage IN (
  'new','assigned','contacted','appointment','visited','trial','consulting','won','lost',
  'caring','booked','trial_club','trial_pt'));
ALTER TABLE public.lead_stage_history ADD CONSTRAINT ck_lead_stage_history_from CHECK (
  from_stage IS NULL OR from_stage IN (
    'new','assigned','contacted','appointment','visited','trial','consulting','won','lost',
    'caring','booked','trial_club','trial_pt'));

-- 3. Bỏ CHECK cũ của leads trước khi đổi dữ liệu.
ALTER TABLE public.leads DROP CONSTRAINT IF EXISTS ck_leads_stage;
ALTER TABLE public.leads DROP CONSTRAINT IF EXISTS ck_leads_1;

-- 4. Đổi dữ liệu + ghi lịch sử trong cùng một lệnh (một ảnh chụp dữ liệu).
WITH doi AS (
  SELECT l.id, l.tenant_id, l.stage AS tu,
         CASE
           WHEN l.stage = 'caring'
                AND (EXISTS (SELECT 1 FROM public.lead_activities a
                              WHERE a.lead_id = l.id AND a.activity_type IN ('call','message','meeting'))
                  OR EXISTS (SELECT 1 FROM public.consultation_appointments h WHERE h.lead_id = l.id))
             THEN 'contacted'
           WHEN l.stage = 'caring' AND l.assigned_sale_id IS NOT NULL THEN 'assigned'
           WHEN l.stage = 'caring' THEN 'new'
           WHEN l.stage = 'new' AND l.assigned_sale_id IS NOT NULL THEN 'assigned'
           WHEN l.stage = 'booked' THEN 'appointment'
           WHEN l.stage IN ('trial_club','trial_pt') THEN 'trial'
         END AS den
    FROM public.leads l
   WHERE l.stage IN ('caring','new','booked','trial_club','trial_pt')
), can_doi AS (
  SELECT * FROM doi WHERE den IS NOT NULL AND den <> tu
), lich_su AS (
  INSERT INTO public.lead_stage_history
         (tenant_id, lead_id, from_stage, to_stage, changed_by, changed_at, reason,
          is_migration_snapshot, idempotency_key)
  SELECT c.tenant_id, c.id, c.tu, c.den, NULL, now(),
         'Chuyển sang 9 giai đoạn SRS v1.0 (V31)', true, 'v31-srs9:' || c.id
    FROM can_doi c
  RETURNING lead_id
)
UPDATE public.leads l
   SET stage = c.den
  FROM can_doi c
 WHERE l.id = c.id
   AND l.id IN (SELECT lead_id FROM lich_su);

-- 5. CHECK mới: đúng 9 giá trị. Còn lead mang giá trị lạ thì lệnh này báo lỗi và cả
--    migration rollback — không đoán thay người vận hành.
ALTER TABLE public.leads ADD CONSTRAINT ck_leads_stage CHECK (stage IN (
  'new','assigned','contacted','appointment','visited','trial','consulting','won','lost'));

COMMENT ON COLUMN public.leads.stage IS
  'SRS v1.0 (V31): new Mới · assigned Đã giao · contacted Đang liên hệ · appointment Đã hẹn · '
  'visited Đã đến CLB · trial Trải nghiệm · consulting Đang tư vấn · won Thành công · lost Không thành công. '
  'won chỉ do hệ thống đặt khi khoản thu đầu tiên được xác nhận.';
