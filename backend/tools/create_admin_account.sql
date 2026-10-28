-- Create a tenant administrator holding every permission in the catalog.
--
--   psql -h <host> -U <user> -d <db> \
--        -v tenant=1 -v login=admin -v password='<mật khẩu mạnh>' \
--        -f tools/create_admin_account.sql
--
-- SỬA 23/09: các tham chiếu dùng `:'login'` / `:'password'` — dạng thay thế CÓ NHÁY của
-- psql — thay cho `:login` / `:password` trần.
--
-- Bản cũ để `:login` trần nên psql chèn nguyên văn vào SQL và `admin` trở thành TÊN CỘT:
-- `ERROR: column "admin" does not exist`. Mật khẩu thì né được vì header bảo người dùng tự
-- bọc nháy, tức hai tham số cùng loại lại truyền theo hai cách khác nhau — chính chỗ bất đối
-- xứng đó sinh ra lỗi. Nay cả hai truyền giá trị TRẦN, psql lo phần nháy, và nó cũng xử lý
-- đúng dấu nháy đơn nằm trong mật khẩu.
--
-- Ai còn dùng lệnh cũ sẽ đặt mật khẩu thành chuỗi kèm nháy — chạy lại với dạng mới là xong,
-- vì script cập nhật mật khẩu chứ không báo lỗi.
--
-- The password is hashed here by pgcrypto (bcrypt, cost 10), which produces the same $2a$
-- format BCryptPasswordEncoder verifies. It is passed as a psql variable so it never has to be
-- written into a file or committed. Re-running with a different password updates the hash.
--
-- ════════════════════════════════════════════════════════════════════
-- This is an explicit grant, NOT a bypass
-- ════════════════════════════════════════════════════════════════════
--
-- There is no code path that treats a role called ADMIN as special — CustomerScopeIT has three
-- cases proving an ADMIN holding no permission reaches nothing. This account is powerful
-- because every permission is written into app_role_permissions for it, one row per code, and
-- every one of those rows is visible, auditable and revocable.
--
-- Scope: the role is assigned in tenant_user_roles ONLY. A role that also appears in
-- user_branch_roles is confined to those branches, so adding a branch row here would silently
-- shrink this account's reach.
--
-- ════════════════════════════════════════════════════════════════════
-- P06 is not settled — this grants five codes that belong to it
-- ════════════════════════════════════════════════════════════════════
--
--   MEMBERSHIP_CHANGE_APPROVE, MEMBERSHIP_CHANGE_APPLY, MEMBERSHIP_USAGE_ADJUST,
--   MEMBER_CONTACT_READ, MEMBER_FINANCE_READ
--
-- Running this file decides, for this tenant, that the administrator holds them. That is the
-- project owner's call to make and it is recorded here rather than buried in a migration. It
-- does not decide anything for any other role: nobody else gains a thing from this file.
--
-- To hold the line on P06 while still having an admin, delete those five rows afterwards:
--
--   DELETE FROM app_role_permissions arp USING permissions p, app_roles r
--    WHERE arp.permission_id = p.id AND arp.role_id = r.id
--      AND arp.tenant_id = <tenant> AND r.code = 'ADMIN'
--      AND p.code IN ('MEMBERSHIP_CHANGE_APPROVE','MEMBERSHIP_CHANGE_APPLY',
--                     'MEMBERSHIP_USAGE_ADJUST','MEMBER_CONTACT_READ','MEMBER_FINANCE_READ');

\if :{?tenant}
\else
  \echo 'ERROR: cần -v tenant=<id>'
  \quit 1
\endif
\if :{?login}
\else
  \set login 'admin'
\endif
\if :{?password}
\else
  \echo 'ERROR: cần -v password="''<mật khẩu>''"'
  \quit 1
\endif

CREATE EXTENSION IF NOT EXISTS pgcrypto;

BEGIN;

-- 1. The ADMIN role for this tenant.
INSERT INTO app_roles (tenant_id, code, name, created_at, updated_at)
SELECT :tenant, 'ADMIN', 'Quản trị hệ thống', now(), now()
WHERE NOT EXISTS (
    SELECT 1 FROM app_roles WHERE tenant_id = :tenant AND code = 'ADMIN');

-- 2. Every code in the catalog, one row each.
--
--    Driven off `permissions` rather than a hand-typed list, so a code added later is picked
--    up by re-running this file instead of being silently missed.
INSERT INTO app_role_permissions (tenant_id, role_id, permission_id)
SELECT :tenant, r.id, p.id
FROM app_roles r
CROSS JOIN permissions p
WHERE r.tenant_id = :tenant AND r.code = 'ADMIN'
ON CONFLICT (tenant_id, role_id, permission_id) DO NOTHING;

-- 3. The account.
INSERT INTO users (tenant_id, login, password_hash, is_active, created_at, updated_at)
SELECT :tenant, :'login', crypt(:'password', gen_salt('bf', 10)), true, now(), now()
WHERE NOT EXISTS (
    SELECT 1 FROM users WHERE tenant_id = :tenant AND login = :'login');

-- Re-running with a new password rotates it rather than failing.
UPDATE users
SET password_hash = crypt(:'password', gen_salt('bf', 10)),
    is_active = true,
    updated_at = now()
WHERE tenant_id = :tenant AND login = :'login';

-- 4. Tenant-level assignment — deliberately no user_branch_roles row.
INSERT INTO tenant_user_roles (tenant_id, user_id, role_id, created_at)
SELECT :tenant, u.id, r.id, now()
FROM users u
JOIN app_roles r ON r.tenant_id = u.tenant_id AND r.code = 'ADMIN'
WHERE u.tenant_id = :tenant AND u.login = :'login'
ON CONFLICT DO NOTHING;

-- Guard: a branch row would confine the account, defeating the point of this file.
DELETE FROM user_branch_roles ubr
USING users u, app_roles r
WHERE ubr.user_id = u.id
  AND ubr.role_id = r.id
  AND ubr.tenant_id = :tenant
  AND u.login = :'login'
  AND r.code = 'ADMIN';

COMMIT;

-- ════════════════════════════════════════════════════════════════════
-- Check
-- ════════════════════════════════════════════════════════════════════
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
WHERE u.tenant_id = :tenant AND u.login = :'login'
GROUP BY u.login, u.is_active, u.password_hash, r.code;

SELECT count(*) AS so_quyen_da_cap,
       (SELECT count(*) FROM permissions) AS tong_so_quyen_trong_catalog
FROM app_role_permissions arp
JOIN app_roles r ON r.id = arp.role_id
WHERE arp.tenant_id = :tenant AND r.code = 'ADMIN';
