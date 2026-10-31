-- =============================================================================
-- V50 — Hạn dùng gói PT tính theo số buổi (31/10/2026)
--
-- Quy tắc của CLB: mỗi buổi PT có hạn 4 ngày, nhân theo số buổi (12 buổi = 48 ngày, 8 buổi = 32 ngày).
-- Trước đây màn Sản phẩm cho nhập hạn dùng gói PT theo THÁNG (gói 12 buổi khai 12 tháng, PT Start 8
-- buổi khai 9 tháng), còn 21 phiên bản gói PT để 0 tháng 0 ngày nên không kích hoạt được.
--
-- Từ bản này màn Sản phẩm tự ghi duration_days = số buổi × 4, duration_months = 0 cho gói PT
-- (SanPhamCommandService); buổi PT tặng của dòng đơn cộng thêm × 4 ngày lúc kích hoạt (HanDungGoi).
-- Migration này đưa các phiên bản gói PT đang có về đúng quy tắc. Số buổi = tổng total_units của quyền
-- lợi 'pt'. Phiên bản chưa có quyền lợi PT (chưa khai số buổi) để nguyên.
--
-- KHÔNG đổi gói (memberships) đã kích hoạt: valid_until của gói đang chạy giữ nguyên tới khi chủ repo
-- quyết định sửa dữ liệu. Gói còn 'pending' sẽ tự nhận hạn mới khi kích hoạt.
-- Chạy lại được (chỉ cập nhật dòng còn lệch).
-- =============================================================================
SET search_path = public, pg_catalog;

WITH buoi AS (
    SELECT pb.product_version_id AS id, sum(pb.total_units) AS so_buoi
      FROM public.plan_benefits pb
     WHERE pb.usage_kind = 'pt' AND pb.total_units IS NOT NULL
     GROUP BY pb.product_version_id
)
UPDATE public.product_versions v
   SET duration_months = 0,
       duration_days   = b.so_buoi * 4,
       updated_at      = now()
  FROM buoi b, public.products p
 WHERE b.id = v.id
   AND p.id = v.product_id
   AND p.product_type = 'pt_package'
   AND b.so_buoi > 0
   AND (v.duration_months <> 0 OR v.duration_days <> b.so_buoi * 4);
