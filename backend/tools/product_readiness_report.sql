-- Báo cáo CHẠY THỬ: phiên bản sản phẩm nào sẽ bị chặn khi bật bộ kiểm điều kiện bán.
--
--   psql "<chuỗi kết nối>" -v tenant=1 -f tools/product_readiness_report.sql
--
-- ════════════════════════════════════════════════════════════════════
-- Đọc báo cáo này TRƯỚC khi bật chặn
-- ════════════════════════════════════════════════════════════════════
--
-- `ProductReadinessService` chạy ở `POST /v1/contracts/preview` và `POST /v1/orders`. Mặc
-- định nó KHÔNG chặn: vi phạm đi vào `notes` của preview và vào log ở mức warn. Bật chặn bằng
--
--   { "membership": { "productReadiness": { "enforced": true } } }
--
-- trong `tenants.settings` (xem `tools/enable_product_readiness.sql`). Từ lúc đó, một phiên
-- bản có vi phạm là một phiên bản KHÔNG BÁN ĐƯỢC. Đây là lý do phải xem danh sách trước:
-- bật chặn mà chưa khai `plan_benefits` cho cả danh mục thì quầy đứng.
--
-- ════════════════════════════════════════════════════════════════════
-- Danh sách này khớp từng dòng với mã Java
-- ════════════════════════════════════════════════════════════════════
--
-- Mã vi phạm dưới đây là HẰNG SỐ trong `ProductReadinessService`. Một báo cáo nói khác mã
-- Java thì tệ hơn là không có báo cáo, nên mỗi CASE ở đây đối ứng một khối if ở đó:
--
--   PRICE_VERSION_NOT_YET_VALID   now < valid_from
--   PRICE_VERSION_EXPIRED         valid_to IS NOT NULL AND now >= valid_to   (valid_to LOẠI TRỪ)
--   ACTIVATION_RATIO_INVALID      activation_payment_ratio NULL hoặc ngoài [0,1]
--   DURATION_MISSING              duration_months + duration_days = 0
--   FAMILY_QUOTA_POLICY_MISSING   max_participants > 1 và quota_policy không thuộc {shared, per_person}
--   BENEFITS_MISSING              không có dòng plan_benefits nào
--   BRANCH_ACCESS_MISSING         không có dòng plan_branch_access nào
--
-- Bốn phép cuối CHỈ áp cho sản phẩm sinh ra gói hội viên; hàng bán lẻ (`retail`) không cần
-- thời hạn hay quyền lợi. Riêng BRANCH_NOT_COVERED (gói không phủ chính CLB đang bán) không có
-- ở đây: nó phụ thuộc CLB của từng đơn, không phải thuộc tính của phiên bản sản phẩm.

\set ON_ERROR_STOP on

-- ════════════════════════════════════════════════════════════════════
-- 1. Mức độ hiện tại
-- ════════════════════════════════════════════════════════════════════

SELECT id,
       coalesce((settings #>> '{membership,productReadiness,enforced}')::boolean, false)
           AS dang_chan,
       CASE WHEN coalesce((settings #>> '{membership,productReadiness,enforced}')::boolean, false)
            THEN 'Đang CHẶN: phiên bản có vi phạm không bán được.'
            ELSE 'Đang CHẠY THỬ: vi phạm chỉ vào notes của preview và vào log.'
       END AS y_nghia
  FROM tenants
 WHERE id = :tenant;

-- ════════════════════════════════════════════════════════════════════
-- 2. Từng phiên bản, kèm danh sách vi phạm
-- ════════════════════════════════════════════════════════════════════
--
-- Chỉ xét phiên bản CÒN BÁN ĐƯỢC về mặt thời gian hoặc SẮP bán: một phiên bản đã hết hiệu lực
-- từ lâu thì không ai định bán nữa, liệt kê nó chỉ làm loãng danh sách. Bỏ dòng WHERE cuối nếu
-- muốn xem trọn danh mục.

WITH v AS (
    SELECT pv.id,
           p.code        AS ma_san_pham,
           p.name        AS ten_san_pham,
           p.product_type,
           pv.version_no,
           pv.valid_from,
           pv.valid_to,
           pv.list_price_gross,
           pv.duration_months,
           pv.duration_days,
           pv.max_participants,
           pv.quota_policy,
           pv.activation_payment_ratio,
           p.product_type IN ('membership','pt_package','class_pack','day_pass','pool_ticket')
               AS sinh_goi,
           (SELECT count(*) FROM plan_benefits pb
             WHERE pb.tenant_id = pv.tenant_id AND pb.product_version_id = pv.id) AS so_quyen_loi,
           (SELECT count(*) FROM plan_branch_access pba
             WHERE pba.tenant_id = pv.tenant_id AND pba.product_version_id = pv.id) AS so_clb
      FROM product_versions pv
      JOIN products p ON p.id = pv.product_id AND p.tenant_id = pv.tenant_id
     WHERE pv.tenant_id = :tenant
       AND (pv.valid_to IS NULL OR pv.valid_to > now())
),
vp AS (
    SELECT v.*,
           array_remove(ARRAY[
               CASE WHEN v.valid_from IS NOT NULL AND now() < v.valid_from
                    THEN 'PRICE_VERSION_NOT_YET_VALID' END,
               CASE WHEN v.valid_to IS NOT NULL AND now() >= v.valid_to
                    THEN 'PRICE_VERSION_EXPIRED' END,
               CASE WHEN v.activation_payment_ratio IS NULL
                      OR v.activation_payment_ratio < 0
                      OR v.activation_payment_ratio > 1
                    THEN 'ACTIVATION_RATIO_INVALID' END,
               CASE WHEN v.sinh_goi
                      AND coalesce(v.duration_months,0) + coalesce(v.duration_days,0) = 0
                    THEN 'DURATION_MISSING' END,
               CASE WHEN v.sinh_goi
                      AND coalesce(v.max_participants,1) > 1
                      AND coalesce(v.quota_policy,'') NOT IN ('shared','per_person')
                    THEN 'FAMILY_QUOTA_POLICY_MISSING' END,
               CASE WHEN v.sinh_goi AND v.so_quyen_loi = 0
                    THEN 'BENEFITS_MISSING' END,
               CASE WHEN v.sinh_goi AND v.so_clb = 0
                    THEN 'BRANCH_ACCESS_MISSING' END
           ], NULL) AS vi_pham
      FROM v
)
SELECT ma_san_pham,
       ten_san_pham,
       product_type,
       version_no,
       list_price_gross,
       duration_months  AS thang,
       duration_days    AS ngay,
       max_participants AS so_nguoi,
       quota_policy,
       so_quyen_loi,
       so_clb,
       CASE WHEN cardinality(vi_pham) = 0 THEN 'BÁN ĐƯỢC' ELSE 'SẼ BỊ CHẶN' END AS ket_qua,
       array_to_string(vi_pham, ', ') AS vi_pham
  FROM vp
 ORDER BY cardinality(vi_pham) DESC, ma_san_pham, version_no;

-- ════════════════════════════════════════════════════════════════════
-- 3. Tổng kết — con số để quyết định có bật chặn được chưa
-- ════════════════════════════════════════════════════════════════════

WITH v AS (
    SELECT pv.id, pv.tenant_id,
           p.product_type IN ('membership','pt_package','class_pack','day_pass','pool_ticket')
               AS sinh_goi,
           (SELECT count(*) FROM plan_benefits pb
             WHERE pb.tenant_id = pv.tenant_id AND pb.product_version_id = pv.id) AS so_quyen_loi,
           (SELECT count(*) FROM plan_branch_access pba
             WHERE pba.tenant_id = pv.tenant_id AND pba.product_version_id = pv.id) AS so_clb,
           coalesce(pv.duration_months,0) + coalesce(pv.duration_days,0) AS thoi_han,
           coalesce(pv.max_participants,1) AS so_nguoi,
           coalesce(pv.quota_policy,'')    AS quota_policy,
           pv.activation_payment_ratio
      FROM product_versions pv
      JOIN products p ON p.id = pv.product_id AND p.tenant_id = pv.tenant_id
     WHERE pv.tenant_id = :tenant
       AND (pv.valid_to IS NULL OR pv.valid_to > now())
)
SELECT count(*)                                                        AS tong_phien_ban,
       count(*) FILTER (WHERE sinh_goi)                                AS phien_ban_sinh_goi,
       count(*) FILTER (WHERE sinh_goi AND so_quyen_loi = 0)           AS thieu_quyen_loi,
       count(*) FILTER (WHERE sinh_goi AND so_clb = 0)                 AS thieu_clb,
       count(*) FILTER (WHERE sinh_goi AND thoi_han = 0)               AS thieu_thoi_han,
       count(*) FILTER (WHERE sinh_goi AND so_nguoi > 1
                          AND quota_policy NOT IN ('shared','per_person')) AS thieu_quota_policy,
       count(*) FILTER (WHERE activation_payment_ratio IS NULL
                          OR activation_payment_ratio < 0
                          OR activation_payment_ratio > 1)             AS ty_le_kich_hoat_sai
  FROM v;

-- ════════════════════════════════════════════════════════════════════
-- 4. Gói ĐÃ BÁN đang mắc ở cùng nguyên nhân
-- ════════════════════════════════════════════════════════════════════
--
-- Điều kiện `BENEFITS_READY` chặn kích hoạt một gói không có quyền lợi. Những gói dưới đây đã
-- được cấp trước khi có bộ kiểm, và chúng sẽ đứng ở "Chờ kích hoạt" cho tới khi phiên bản sản
-- phẩm được khai `plan_benefits` — rồi cấp lại quyền lợi cho gói (chưa có lệnh tự động; xem
-- phần retry-activation).

SELECT m.membership_no,
       m.status,
       p.code  AS ma_san_pham,
       pv.version_no,
       (SELECT count(*) FROM membership_entitlements e
         WHERE e.tenant_id = m.tenant_id AND e.membership_id = m.id) AS quyen_loi_cua_goi,
       (SELECT count(*) FROM plan_benefits pb
         WHERE pb.tenant_id = pv.tenant_id AND pb.product_version_id = pv.id) AS quyen_loi_cua_danh_muc
  FROM memberships m
  JOIN order_items     oi ON oi.id = m.order_item_id
  JOIN product_versions pv ON pv.id = oi.product_version_id
  JOIN products         p  ON p.id  = pv.product_id
 WHERE m.tenant_id = :tenant
   AND NOT EXISTS (SELECT 1 FROM membership_entitlements e
                    WHERE e.tenant_id = m.tenant_id AND e.membership_id = m.id)
 ORDER BY m.membership_no;
