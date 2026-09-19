-- ════════════════════════════════════════════════════════════════════
-- VFL CRM — chạy một lần trên Supabase SQL Editor
--
-- ĐỔI 'DOI_MAT_KHAU_NAY' Ở BƯỚC 3 THÀNH MẬT KHẨU THẬT TRƯỚC KHI CHẠY.
-- Cả file chạy lại được nhiều lần, không hỏng dữ liệu đang có.
--
-- Bước 1+2  thêm TỪ VỰNG quyền (chỉ INSERT vào permissions, không cấp cho ai)
-- Bước 3    tạo tài khoản sysadmin giữ mọi quyền, phạm vi toàn đơn vị
-- Bước 4    bật P01 — sửa lỗi "Tạo hồ sơ hội viên thủ công chưa được mở"
-- Bước 5    kiểm lại
--
-- Bước 3 cấp cả 5 mã thuộc chính sách P06 còn đang mở:
--   MEMBERSHIP_CHANGE_APPROVE, MEMBERSHIP_CHANGE_APPLY, MEMBERSHIP_USAGE_ADJUST,
--   MEMBER_CONTACT_READ, MEMBER_FINANCE_READ
-- Muốn giữ P06 đóng thì chạy thêm phần gỡ ở cuối file.
-- ════════════════════════════════════════════════════════════════════

-- ── Bước 1: quyền của phân hệ khách hàng ────────────────────────────
INSERT INTO permissions (code, description, created_at, updated_at) VALUES
  ('CUSTOMER_READ',
   'Xem khách hàng tại các CLB được cấp quyền',
   now(), now()),
  ('CUSTOMER_WRITE',
   'Sửa khách hàng tại các CLB được cấp quyền',
   now(), now()),
  ('CUSTOMER_CREATE',
   'Tiếp nhận khách hàng mới tại các CLB được cấp quyền',
   now(), now()),
  ('CUSTOMER_READ_ASSIGNED',
   'Chỉ xem khách hàng đang được phân công cho mình',
   now(), now()),
  ('CUSTOMER_WRITE_ASSIGNED',
   'Chỉ sửa khách hàng đang được phân công cho mình',
   now(), now()),
  ('CUSTOMER_LOOKUP',
   'Tra cứu tối thiểu liên CLB để chống tạo trùng khách hàng; chỉ trả về dấu hiệu trùng, không trả hồ sơ',
   now(), now())
ON CONFLICT (code) DO NOTHING;

-- ── Bước 2: phần còn lại của catalog ────────────────────────────────
-- Ứng dụng kiểm 24 mã; trước đây bảng chỉ có một phần, nên những mã
-- thiếu không role nào cấp được — hành động đó không phải bị hạn chế
-- mà là không thể với tới.
INSERT INTO permissions (code, description, created_at, updated_at) VALUES
  ('ACCESS_CHECKIN',             'Thực hiện check-in / check-out tại CLB', now(), now()),
  ('ACCESS_MANAGE',              'Quản lý token ra vào và lịch sử truy cập', now(), now()),

  ('MEMBERSHIP_CHANGE_APPROVE',  'Duyệt yêu cầu thay đổi gói hội viên (P06)', now(), now()),
  ('MEMBERSHIP_CHANGE_APPLY',    'Áp dụng yêu cầu thay đổi gói đã duyệt (P06)', now(), now()),
  ('MEMBERSHIP_USAGE_ADJUST',    'Điều chỉnh số lượt sử dụng của gói (P06)', now(), now()),
  ('MEMBERSHIP_USAGE_READ',      'Xem lịch sử sử dụng gói', now(), now()),
  ('MEMBER_CONTACT_READ',        'Xem thông tin liên hệ chưa che của hội viên (P06)', now(), now()),
  ('MEMBER_FINANCE_READ',        'Xem thông tin tài chính của hội viên (P06)', now(), now()),

  ('SALES_WRITE',                'Tạo và xác nhận đơn hàng', now(), now()),
  ('ORDER_CREATE',               'Tạo đơn hàng', now(), now()),
  ('FINANCE_WRITE',              'Ghi nhận thanh toán, hoàn tiền', now(), now()),

  ('CRM_READ',                   'Xem lead và hoạt động chăm sóc', now(), now()),
  ('CRM_WRITE',                  'Tạo và cập nhật lead, hoạt động chăm sóc', now(), now()),

  ('BRANCH_MANAGE',              'Quản lý CLB và khu vực tập', now(), now()),
  ('CATALOG_MANAGE',             'Quản lý sản phẩm và phiên bản giá', now(), now()),
  ('HR_MANAGE',                  'Quản lý nhân viên, ca làm, bảng lương', now(), now())
ON CONFLICT (code) DO NOTHING;

-- ── Bước 3: tài khoản quản trị ──────────────────────────────────────
-- KHÔNG phải bypass: không có chỗ nào trong code coi role tên ADMIN là
-- đặc biệt. Tài khoản này mạnh vì mỗi quyền là một dòng trong
-- app_role_permissions — xem được, kiểm toán được, thu hồi được.
--
-- Phạm vi: chỉ gán ở tenant_user_roles. Thêm dòng user_branch_roles sẽ
-- BÓ tài khoản vào CLB đó, làm hỏng ý nghĩa của tài khoản này.
-- Supabase để extension trong schema `extensions`, đã nằm sẵn trong search_path.
-- Nếu báo 'function gen_salt does not exist', đổi crypt(...) -> extensions.crypt(...)
-- và gen_salt(...) -> extensions.gen_salt(...) ở hai câu dưới.
CREATE EXTENSION IF NOT EXISTS pgcrypto;

BEGIN;

INSERT INTO app_roles (tenant_id, code, name, created_at, updated_at)
SELECT 1, 'ADMIN', 'Quản trị hệ thống', now(), now()
WHERE NOT EXISTS (
    SELECT 1 FROM app_roles WHERE tenant_id = 1 AND code = 'ADMIN');

INSERT INTO app_role_permissions (tenant_id, role_id, permission_id)
SELECT 1, r.id, p.id
FROM app_roles r
CROSS JOIN permissions p
WHERE r.tenant_id = 1 AND r.code = 'ADMIN'
ON CONFLICT (tenant_id, role_id, permission_id) DO NOTHING;

INSERT INTO users (tenant_id, login, password_hash, is_active, created_at, updated_at)
SELECT 1, 'sysadmin', crypt('123456', gen_salt('bf', 10)), true, now(), now()
WHERE NOT EXISTS (
    SELECT 1 FROM users WHERE tenant_id = 1 AND login = 'sysadmin');

UPDATE users
SET password_hash = crypt('123456', gen_salt('bf', 10)),
    is_active = true,
    updated_at = now()
WHERE tenant_id = 1 AND login = 'sysadmin';

INSERT INTO tenant_user_roles (tenant_id, user_id, role_id, created_at)
SELECT 1, u.id, r.id, now()
FROM users u
JOIN app_roles r ON r.tenant_id = u.tenant_id AND r.code = 'ADMIN'
WHERE u.tenant_id = 1 AND u.login = 'sysadmin'
ON CONFLICT DO NOTHING;

DELETE FROM user_branch_roles ubr
USING users u, app_roles r
WHERE ubr.user_id = u.id
  AND ubr.role_id = r.id
  AND ubr.tenant_id = 1
  AND u.login = 'sysadmin'
  AND r.code = 'ADMIN';

COMMIT;

SELECT u.login,
       u.is_active,
       left(u.password_hash, 4) AS hash_kind,
       r.code AS role,
       CASE WHEN count(ubr.branch_id) = 0 THEN 'TENANT (toàn đơn vị)'
            ELSE 'BRANCH — SAI, tài khoản đang bị bó vào CLB' END AS scope
FROM users u
JOIN tenant_user_roles tur ON tur.user_id = u.id AND tur.tenant_id = u.tenant_id
JOIN app_roles r ON r.id = tur.role_id
LEFT JOIN user_branch_roles ubr ON ubr.user_id = u.id AND ubr.role_id = r.id
WHERE u.tenant_id = 1 AND u.login = 'sysadmin'
GROUP BY u.login, u.is_active, u.password_hash, r.code;

-- ── Bước 4: bật P01 (tạo hội viên thủ công) ─────────────────────────
-- configured phải là true tường minh; thiếu nó thì hệ thống vẫn từ chối,
-- để người đang nhập dở cấu hình không vô tình mở.
UPDATE tenants
SET settings = COALESCE(settings, '{}'::jsonb)
             || jsonb_build_object('member', jsonb_build_object('manualCreation',
                  jsonb_build_object('configured', true,
                                     'allowed', true,
                                     'allowNewCustomer', true))),
    updated_at = now()
WHERE id = 1;

-- ── Bước 5: kiểm lại ────────────────────────────────────────────────
-- so_quyen_da_cap PHẢI bằng tong_catalog.
SELECT (SELECT count(*) FROM app_role_permissions arp
          JOIN app_roles r ON r.id = arp.role_id
        WHERE arp.tenant_id = 1 AND r.code = 'ADMIN')      AS so_quyen_da_cap,
       (SELECT count(*) FROM permissions)                   AS tong_catalog,
       (SELECT settings #> '{member,manualCreation}'
          FROM tenants WHERE id = 1)                        AS p01,
       (SELECT count(*) FROM user_branch_roles ubr
          JOIN users u ON u.id = ubr.user_id
        WHERE u.login = 'sysadmin')                         AS phai_bang_0;

-- ════════════════════════════════════════════════════════════════════
-- TÙY CHỌN — giữ P06 đóng: gỡ đúng 5 mã đó khỏi ADMIN
-- Chỉ chạy nếu anh muốn hoãn quyết định P06.
-- ════════════════════════════════════════════════════════════════════
-- DELETE FROM app_role_permissions arp
--  USING permissions p, app_roles r
--  WHERE arp.permission_id = p.id
--    AND arp.role_id = r.id
--    AND arp.tenant_id = 1
--    AND r.code = 'ADMIN'
--    AND p.code IN ('MEMBERSHIP_CHANGE_APPROVE','MEMBERSHIP_CHANGE_APPLY',
--                   'MEMBERSHIP_USAGE_ADJUST','MEMBER_CONTACT_READ',
--                   'MEMBER_FINANCE_READ');
