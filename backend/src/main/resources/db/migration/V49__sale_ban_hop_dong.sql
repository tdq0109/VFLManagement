-- =============================================================================
-- V49 — Hợp đồng ghi tối đa 2 sale bán (phản hồi 30/10/2026)
--
--   Dùng bảng có sẵn sales_attributions (V0), nhóm SALE, chia đều 1/n. Sửa báo giá thay toàn bộ dòng
--   đơn nên phải XOÁ sale bán cũ trước (khoá ngoại tới order_items) — crm_app chưa có quyền DELETE
--   trên bảng này (V28 chỉ cấp SELECT, INSERT, UPDATE).
--
-- Chỉ cấp quyền. Không đổi cấu trúc, không đổi dữ liệu.
-- =============================================================================
SET search_path = public, pg_catalog;

DO $$
BEGIN
  IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'crm_app') THEN
    GRANT DELETE ON public.sales_attributions TO crm_app;
  END IF;
END $$;

COMMENT ON TABLE public.sales_attributions IS 'Sale / PT được ghi cho từng dòng đơn (thay SALE1/SALE2/PT1/PT2 bằng N dòng). Tổng share_ratio = 1 trong từng nhóm của mỗi dòng. Từ V49 (30/10/2026): hợp đồng ghi tối đa 2 sale bán, chia đều 1/n; báo cáo Hiệu suất bán hàng và hoa hồng đọc bảng này.';
