-- Chuẩn bị DB CỤC BỘ dựng từ dump Supabase (supabase_pull.ps1, trước 01/10/2026) để chạy V28 → V36.
--
-- KHÔNG phải migration, KHÔNG chạy lên Supabase. Supabase đã ở V28+ và đã ghi checksum của V28 trong
-- flyway_schema_history, nên không sửa được V28; dump cũ thì lệch ba chỗ so với lúc Supabase chạy V28:
--
--   1. consultation_appointments thiếu ck_v2_consultation_appointments_2 — V28 DROP không có IF EXISTS.
--      Thêm lại (NOT VALID, chỉ để V28 có cái mà gỡ rồi tạo bản mới).
--   2. lead_stage_history còn ck_lead_stage_history_stages (bộ giai đoạn cũ của tdq0109) — V31 chỉ gỡ
--      _to/_from nên ghi dòng snapshot 9 giai đoạn bị chặn.
--   3. leads còn ck_leads_opportunity_type (new_sale | renewal) — V33 chuyển lead sang 'upsell' bị chặn.
--
-- Chạy lại được. Cách dùng (DB docker crm-local-db):
--   docker exec -i crm-local-db psql -U crm_local -d crm_local < tools/local_prep_truoc_v28.sql
--   .\tools\local_db.ps1 up

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM flyway_schema_history WHERE version = '28' AND success) THEN
        IF NOT EXISTS (SELECT 1 FROM pg_constraint
                        WHERE conrelid = 'public.consultation_appointments'::regclass
                          AND conname = 'ck_v2_consultation_appointments_2') THEN
            ALTER TABLE public.consultation_appointments ADD CONSTRAINT ck_v2_consultation_appointments_2
                CHECK (status IN ('scheduled', 'arrived', 'completed', 'cancelled', 'no_show', 'rescheduled'))
                NOT VALID;
        END IF;
    END IF;
END $$;

ALTER TABLE public.lead_stage_history DROP CONSTRAINT IF EXISTS ck_lead_stage_history_stages;
ALTER TABLE public.leads DROP CONSTRAINT IF EXISTS ck_leads_opportunity_type;
