-- =============================================================================
-- V56 — Gói nhiều người lập trước 02/11 còn thiếu quota_policy (03/11/2026)
--
-- Thu tiền gói Family / 2 người báo "Gói nhiều người (maxParticipants=2) chưa cấu hình chính sách quota (D13)".
-- PR #30 đã cho màn Sản phẩm tự đặt quota_policy khi tạo / sửa gói, và prod đã được sửa dữ liệu tay ngày 02/11;
-- nhưng DB nào chép dữ liệu sản phẩm từ trước đó (bản test test.vfl.vn nạp từ production 31/10) vẫn còn
-- phiên bản thiếu. Điền theo đúng quy tắc của SanPhamCommandService.chinhSachQuota (quyết định 02/11
-- "Family riêng, PT chung"):
--   hội viên (revenue_category MBS) nhiều người → per_person; PT 1 kèm N và hàng khác → shared.
-- Chỉ chạm dòng đang NULL; DB đã đủ (prod) thì không đổi gì. Chạy lại được.
-- =============================================================================
SET search_path = public, pg_catalog;

UPDATE public.product_versions v
   SET quota_policy = CASE WHEN p.revenue_category = 'MBS' THEN 'per_person' ELSE 'shared' END,
       updated_at = now()
  FROM public.products p
 WHERE p.tenant_id = v.tenant_id
   AND p.id = v.product_id
   AND coalesce(v.max_participants, 1) > 1
   AND v.quota_policy IS NULL;
