-- lead_stage_history phải nhận cùng bộ bước với leads.stage.
--
-- V6 hợp nhất từ vựng bước của leads (bộ cũ V0 + bộ của màn Lead: caring, booked, trial_club,
-- trial_pt) nhưng bỏ sót hai CHECK của bảng lịch sử. Mọi lần chuyển lead sang một bước mới đều
-- ghi một dòng lịch sử trong cùng transaction, nên DB từ chối cả lệnh: giao sale (→ caring),
-- đặt lịch hẹn (→ booked), tập thử (→ trial_*) đều hỏng trên mọi database đã chạy V6.
--
-- Bộ bước ở đây phải trùng ck_leads_stage của V6. Dữ liệu cũ chỉ có bộ V0, nằm gọn trong bộ
-- mới, nên thêm ràng buộc ở dạng thường là an toàn.
ALTER TABLE public.lead_stage_history DROP CONSTRAINT IF EXISTS ck_v2_lead_stage_history_1;
ALTER TABLE public.lead_stage_history DROP CONSTRAINT IF EXISTS ck_v2_lead_stage_history_2;

ALTER TABLE public.lead_stage_history ADD CONSTRAINT ck_lead_stage_history_to CHECK (to_stage IN (
  'new','contacted','appointment','visited','trial','consulting','won','lost',
  'caring','booked','trial_club','trial_pt'));

ALTER TABLE public.lead_stage_history ADD CONSTRAINT ck_lead_stage_history_from CHECK (
  from_stage IS NULL OR from_stage IN (
    'new','contacted','appointment','visited','trial','consulting','won','lost',
    'caring','booked','trial_club','trial_pt'));
