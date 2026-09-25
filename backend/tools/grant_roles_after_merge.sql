-- Cấp quyền cho các vai trò sau khi merge tdq0109 vào integration/contracts-promotions.
--
--   psql "<chuỗi kết nối>" -v tenant=<id tenant> -f tools/grant_roles_after_merge.sql
--
-- Các migration V7–V23 chỉ KHAI mã quyền vào danh mục, không cấp cho ai (xem
-- SchemaConformanceIT.migrationsGrantNothing). Trên dữ liệu Supabase dev (26/09/2026) 14 mã
-- chưa vai trò nào có — hợp đồng, khuyến mãi, tài khoản, đối soát — nên ví dụ `gd` xác nhận
-- hợp đồng nhận "Permission 'CONTRACT_CONFIRM' not granted at branch 3".
--
-- CHỈ THÊM, không gỡ quyền nào đang có. Chạy lại nhiều lần không sao (ON CONFLICT DO NOTHING).
-- Quyết định của chủ dự án ngày 26/09/2026:
--   · Sale (STAFF) chốt bán được: lập + xác nhận hợp đồng, áp khuyến mãi, tạo khách.
--     Luật "người lập không tự xác nhận hợp đồng của mình" trong code vẫn giữ nguyên.
--   · ADMIN có mọi mã (trừ PRODUCT_SET_FLOOR — đã bỏ giá sàn).
--   · Các vai trò khác thêm quyền tương ứng việc của họ (bảng dưới).

\set ON_ERROR_STOP on

BEGIN;

CREATE TEMP TABLE _cap (vai_tro text, ma text) ON COMMIT DROP;

INSERT INTO _cap (vai_tro, ma)
SELECT 'ADMIN', code FROM permissions WHERE code <> 'PRODUCT_SET_FLOOR';

INSERT INTO _cap (vai_tro, ma) VALUES
  -- Giám đốc: toàn quyền bán hàng, khuyến mãi, tài khoản, đối soát.
  ('DIRECTOR', 'CONTRACT_VIEW'), ('DIRECTOR', 'CONTRACT_CREATE'), ('DIRECTOR', 'CONTRACT_CONFIRM'),
  ('DIRECTOR', 'CONTRACT_DISCOUNT_MANUAL'),
  ('DIRECTOR', 'PROMOTION_READ'), ('DIRECTOR', 'PROMOTION_APPLY'), ('DIRECTOR', 'PROMOTION_MANAGE'),
  ('DIRECTOR', 'ACCOUNT_VIEW'), ('DIRECTOR', 'ACCOUNT_MANAGE'), ('DIRECTOR', 'ACCOUNT_ROLE_ASSIGN'),
  ('DIRECTOR', 'RECONCILIATION_VIEW'), ('DIRECTOR', 'MEMBERSHIP_ACTIVATION_RETRY'),
  ('DIRECTOR', 'CUSTOMER_READ'), ('DIRECTOR', 'CUSTOMER_WRITE'), ('DIRECTOR', 'CUSTOMER_CREATE'),
  ('DIRECTOR', 'CUSTOMER_LOOKUP'),
  ('DIRECTOR', 'MEMBERSHIP_CHANGE_APPROVE'), ('DIRECTOR', 'MEMBERSHIP_CHANGE_APPLY'),
  ('DIRECTOR', 'MEMBERSHIP_USAGE_READ'), ('DIRECTOR', 'MEMBER_CONTACT_READ'), ('DIRECTOR', 'MEMBER_FINANCE_READ'),

  -- Kế toán: xem + xác nhận hợp đồng, đối soát, tài chính hội viên.
  ('ACCOUNTANT', 'CONTRACT_VIEW'), ('ACCOUNTANT', 'CONTRACT_CONFIRM'),
  ('ACCOUNTANT', 'PROMOTION_READ'), ('ACCOUNTANT', 'RECONCILIATION_VIEW'),
  ('ACCOUNTANT', 'CUSTOMER_READ'), ('ACCOUNTANT', 'CUSTOMER_LOOKUP'), ('ACCOUNTANT', 'MEMBER_FINANCE_READ'),

  -- Trưởng nhóm sale: như sale, thấy khách cả CLB.
  ('LEADER', 'CONTRACT_VIEW'), ('LEADER', 'CONTRACT_CREATE'), ('LEADER', 'CONTRACT_CONFIRM'),
  ('LEADER', 'PROMOTION_READ'), ('LEADER', 'PROMOTION_APPLY'),
  ('LEADER', 'CUSTOMER_READ'), ('LEADER', 'CUSTOMER_WRITE'), ('LEADER', 'CUSTOMER_CREATE'),
  ('LEADER', 'CUSTOMER_LOOKUP'), ('LEADER', 'MEMBERSHIP_USAGE_READ'),

  -- Sale: chốt bán được.
  ('STAFF', 'CONTRACT_VIEW'), ('STAFF', 'CONTRACT_CREATE'), ('STAFF', 'CONTRACT_CONFIRM'),
  ('STAFF', 'PROMOTION_READ'), ('STAFF', 'PROMOTION_APPLY'),
  ('STAFF', 'CUSTOMER_CREATE'), ('STAFF', 'CUSTOMER_READ_ASSIGNED'), ('STAFF', 'CUSTOMER_WRITE_ASSIGNED'),
  ('STAFF', 'CUSTOMER_LOOKUP'),

  -- HLV: xem khách / hội viên mình phụ trách và số buổi còn lại.
  ('COACH', 'CUSTOMER_READ_ASSIGNED'), ('COACH', 'MEMBERSHIP_USAGE_READ');

-- Mã không có trong danh mục = gõ sai; dừng hẳn thay vì lặng lẽ bỏ qua.
DO $$
DECLARE thieu text;
BEGIN
    SELECT string_agg(DISTINCT c.ma, ', ') INTO thieu
      FROM _cap c WHERE NOT EXISTS (SELECT 1 FROM permissions p WHERE p.code = c.ma);
    IF thieu IS NOT NULL THEN
        RAISE EXCEPTION 'Mã quyền không có trong danh mục: %', thieu;
    END IF;
END $$;

INSERT INTO app_role_permissions (tenant_id, role_id, permission_id)
SELECT :tenant, r.id, p.id
  FROM _cap c
  JOIN app_roles r ON r.tenant_id = :tenant AND r.code = c.vai_tro
  JOIN permissions p ON p.code = c.ma
ON CONFLICT DO NOTHING;

-- Kết quả: số mã mỗi vai trò đang có.
SELECT r.code AS vai_tro, count(*) AS so_ma
  FROM app_role_permissions rp JOIN app_roles r ON r.id = rp.role_id
 WHERE rp.tenant_id = :tenant
 GROUP BY r.code ORDER BY so_ma DESC;

COMMIT;
