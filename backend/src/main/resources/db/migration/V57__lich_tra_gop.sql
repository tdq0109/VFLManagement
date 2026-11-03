-- =============================================================================
-- V57 — Lịch trả góp của hợp đồng (03/11/2026)
--
-- Màn Hợp đồng sửa được lịch kỳ góp (payment_installments): lưu lại = thay toàn bộ lịch của đơn, nên ứng dụng
-- (crm_app) cần quyền DELETE trên bảng này. V0_1 chỉ cấp SELECT/INSERT/UPDATE. Kỳ đã có phân bổ tiền
-- (installment_allocations) vẫn được khoá ngoại giữ lại — ứng dụng hiện không ghi bảng đó.
-- Chạy lại được.
-- =============================================================================
SET search_path = public, pg_catalog;

DO $$
BEGIN
  IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'crm_app') THEN
    GRANT DELETE ON public.payment_installments TO crm_app;
  END IF;
END $$;
