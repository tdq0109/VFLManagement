-- Khai quyền lợi cho HAI sản phẩm E2E, để luồng hợp đồng → gói chạy được đầu-cuối.
--
--   psql "<chuỗi kết nối>" -v tenant=1 -f tools/seed_plan_benefits_e2e.sql
--
-- ════════════════════════════════════════════════════════════════════
-- Phạm vi: CHỈ hai mã E2E-*, và chỉ ở môi trường thử
-- ════════════════════════════════════════════════════════════════════
--
-- File này chạm đúng hai sản phẩm `E2E-CT-SINGLE` và `E2E-CT-FAMILY` — hai thứ được dựng để
-- kiểm thử. Nó KHÔNG khai quyền lợi cho sản phẩm thật, và cố ý không làm thế: quyền lợi của
-- một gói bán cho khách (vào phòng gym mấy lần, được bao nhiêu buổi PT, khung giờ nào) là
-- quyết định kinh doanh, không phải thứ đoán ra từ tên sản phẩm. Muốn khai sản phẩm thật thì
-- dùng cùng khuôn INSERT dưới đây với con số do chủ dự án chốt.
--
-- ════════════════════════════════════════════════════════════════════
-- Nội dung được khai, và vì sao
-- ════════════════════════════════════════════════════════════════════
--
--   service_type GYM       Chưa có loại dịch vụ nào trong CSDL, nên phải tạo trước: cột
--                          `plan_benefits.service_type_id` là khoá ngoại BẮT BUỘC.
--   usage_kind   access    Vào cửa tập, khớp bản chất "thẻ hội viên" của hai sản phẩm.
--   total_units  NULL      Không giới hạn lượt. `MembershipGrantService` đọc NULL thành
--                          `is_unlimited = true` và KHÔNG ghi dòng mở quỹ trong usage_ledger —
--                          đúng với thẻ tháng, thứ tính theo thời hạn chứ không theo lượt.
--   allocation_scope
--     SINGLE     shared    Gói một người; 'shared' nghĩa là quyền lợi thuộc về GÓI.
--     FAMILY     shared    Khớp `quota_policy = 'shared'` đã đặt trên phiên bản. Hai giá trị
--                          này phải cùng nói một chuyện: 'per_person' ở đây mà 'shared' ở kia
--                          sẽ cấp cho mỗi người một quyền lợi riêng trong một gói dùng chung.
--
-- Không đặt `daily_limit`, `allowed_weekdays` hay khung giờ: bỏ trống = không hạn chế, và một
-- hạn chế bịa ra sẽ làm ca kiểm thử thất bại vì lý do không ai chủ ý đặt.

\set ON_ERROR_STOP on

BEGIN;

-- ── 1. Loại dịch vụ ─────────────────────────────────────────────────
INSERT INTO service_types (tenant_id, code, name, is_active, created_at, updated_at)
SELECT :tenant, 'GYM', 'Phòng tập', true, now(), now()
 WHERE NOT EXISTS (SELECT 1 FROM service_types
                    WHERE tenant_id = :tenant AND code = 'GYM');

-- ── 2. Quyền lợi cho hai phiên bản E2E ──────────────────────────────
--
-- `ix_v2_053` là UNIQUE trên (tenant, product_version, service_type, usage_kind), nên
-- ON CONFLICT DO NOTHING làm file này chạy lại được mà không nhân đôi.
INSERT INTO plan_benefits
       (tenant_id, product_version_id, service_type_id, usage_kind, allocation_scope,
        total_units, units_per_use, created_at, updated_at)
SELECT :tenant, pv.id, st.id, 'access', 'shared',
       NULL, 1, now(), now()
  FROM product_versions pv
  JOIN products p     ON p.id = pv.product_id AND p.tenant_id = pv.tenant_id
  JOIN service_types st ON st.tenant_id = pv.tenant_id AND st.code = 'GYM'
 WHERE pv.tenant_id = :tenant
   AND p.code IN ('E2E-CT-SINGLE', 'E2E-CT-FAMILY')
ON CONFLICT (tenant_id, product_version_id, service_type_id, usage_kind) DO NOTHING;

COMMIT;

-- ════════════════════════════════════════════════════════════════════
-- Kiểm sau khi chạy
-- ════════════════════════════════════════════════════════════════════

SELECT p.code AS ma_san_pham, pv.version_no, st.code AS dich_vu,
       pb.usage_kind, pb.allocation_scope,
       coalesce(pb.total_units::text, 'không giới hạn') AS so_luot,
       pv.quota_policy,
       CASE WHEN coalesce(pv.max_participants,1) > 1
                 AND pv.quota_policy IS DISTINCT FROM
                     CASE pb.allocation_scope WHEN 'per_person' THEN 'per_person' ELSE 'shared' END
            THEN 'LỆCH: allocation_scope không khớp quota_policy'
            ELSE 'khớp' END AS doi_chieu
  FROM plan_benefits pb
  JOIN product_versions pv ON pv.id = pb.product_version_id
  JOIN products p          ON p.id  = pv.product_id
  JOIN service_types st    ON st.id = pb.service_type_id
 WHERE pb.tenant_id = :tenant
 ORDER BY p.code, pv.version_no;

-- Còn phiên bản sinh gói nào chưa có quyền lợi không? (kỳ vọng ở môi trường thử: 0)
SELECT count(*) AS phien_ban_con_thieu_quyen_loi
  FROM product_versions pv
  JOIN products p ON p.id = pv.product_id AND p.tenant_id = pv.tenant_id
 WHERE pv.tenant_id = :tenant
   AND (pv.valid_to IS NULL OR pv.valid_to > now())
   AND p.product_type IN ('membership','pt_package','class_pack','day_pass','pool_ticket')
   AND NOT EXISTS (SELECT 1 FROM plan_benefits pb
                    WHERE pb.tenant_id = pv.tenant_id AND pb.product_version_id = pv.id);
