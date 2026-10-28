-- Bật CHẶN bán sản phẩm chưa đủ điều kiện.
--
--   psql "<chuỗi kết nối>" -v tenant=1 -f tools/enable_product_readiness.sql
--
-- ════════════════════════════════════════════════════════════════════
-- ĐỪNG chạy file này trước khi đọc báo cáo
-- ════════════════════════════════════════════════════════════════════
--
-- Chạy `tools/product_readiness_report.sql` trước. Nếu cột `thieu_quyen_loi` còn khác 0 thì
-- bật chặn sẽ làm MỌI hợp đồng chứa các phiên bản đó không lập được — quầy đứng, và người bán
-- không có cách nào tự gỡ. Thứ tự đúng là: khai `plan_benefits` cho danh mục → chạy lại báo
-- cáo đến khi sạch → mới chạy file này.
--
-- Muốn tắt lại: đổi `true` thành `false` ở câu UPDATE dưới rồi chạy lại. Không cần xoá khoá.

\set ON_ERROR_STOP on

-- ════════════════════════════════════════════════════════════════════
-- Chốt chặn: không bật khi danh mục chưa sẵn sàng
-- ════════════════════════════════════════════════════════════════════
--
-- Kiểm bằng \gset + \if chứ KHÔNG bằng khối DO: psql không nội suy `:tenant` bên trong chuỗi
-- dollar-quote, nên `:tenant` trong một khối DO sẽ tới server nguyên văn và câu lệnh hỏng.

SELECT (count(*) > 0) AS chua_san_sang,
       count(*)       AS so_phien_ban_thieu
  FROM product_versions pv
  JOIN products p ON p.id = pv.product_id AND p.tenant_id = pv.tenant_id
 WHERE pv.tenant_id = :tenant
   AND (pv.valid_to IS NULL OR pv.valid_to > now())
   AND p.product_type IN ('membership','pt_package','class_pack','day_pass','pool_ticket')
   AND NOT EXISTS (SELECT 1 FROM plan_benefits pb
                    WHERE pb.tenant_id = pv.tenant_id
                      AND pb.product_version_id = pv.id)
\gset

\if :chua_san_sang
\echo '────────────────────────────────────────────────────────────────'
\echo 'DỪNG: còn' :so_phien_ban_thieu 'phiên bản sản phẩm chưa khai plan_benefits.'
\echo 'Bật chặn bây giờ sẽ khiến không lập được hợp đồng cho chúng.'
\echo 'Chạy tools/product_readiness_report.sql để xem danh sách, khai quyền lợi, rồi quay lại.'
\echo '────────────────────────────────────────────────────────────────'
-- Thoát bằng LỖI, không bằng `\quit`: `\quit` trả mã thoát 0, nên một lần chạy bị chặn trông
-- y hệt một lần chạy thành công với bất cứ thứ gì gọi file này. Khối DO không chứa `:tenant`
-- nên không vướng chuyện psql không nội suy trong chuỗi dollar-quote.
DO $$ BEGIN
    RAISE EXCEPTION 'Danh mục chưa sẵn sàng — xem thông điệp ngay phía trên.';
END $$;
\endif

BEGIN;

-- Hợp nhất bằng `||`, KHÔNG dùng jsonb_set: `jsonb_set(…, create_missing := true)` chỉ tạo
-- được khoá CUỐI, nhánh cha `membership` phải có sẵn. Với `settings = '{}'` thì nó chạy không
-- lỗi và không đổi gì — đúng cái bẫy đã mắc ở tools/configure_p02_activation.sql.
UPDATE tenants
   SET settings = COALESCE(settings, '{}'::jsonb)
                  || jsonb_build_object('membership',
                       COALESCE(settings -> 'membership', '{}'::jsonb)
                       || jsonb_build_object('productReadiness',
                            jsonb_build_object('enforced', true))),
       updated_at = now()
 WHERE id = :tenant;

COMMIT;

-- Kiểm: đọc ra đúng chưa, và P02 có còn nguyên không (hai khối độc lập, `||` phải giữ cả hai).
SELECT id,
       settings #> '{membership,productReadiness}' AS product_readiness,
       settings #> '{membership,activation}'       AS p02_activation
  FROM tenants
 WHERE id = :tenant;
