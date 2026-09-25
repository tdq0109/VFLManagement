-- Demo role → customer-permission grants.
--
--   psql -h <host> -U <user> -d <db> -v tenant=1 -f tools/demo_role_grants.sql
--
-- SEPARATE ON PURPOSE. This file grants permissions to the demo roles and does nothing else:
-- it does not switch on P01 and does not create demo packages (tools/enable_p01_and_demo_packages.sql
-- does those). Turning one on must never drag the others in.
--
-- The permission CODES come from migrations V4, V5 and V7 and are global. WHO holds them is per-tenant
-- data, which is why it lives here and not in a migration. Idempotent.
--
-- ════════════════════════════════════════════════════════════════════
-- How scope is decided — read this before changing the grants
-- ════════════════════════════════════════════════════════════════════
--
-- PermissionEvaluator derives scope from WHERE the role is assigned, not from the role name:
--
--   tenant_user_roles  only            -> TENANT scope (the whole tenant)
--   user_branch_roles  (any row)       -> BRANCH scope, and ONLY those branches
--
-- A role listed in user_branch_roles is removed from the tenant-level set entirely. So a role
-- assigned in BOTH tables ends up branch-scoped. The seeded demo data assigns every user in
-- both tables, which means DIRECTOR is currently confined to its two clubs.
--
-- "Director reads/writes the whole tenant when explicitly assigned" is expressed by giving
-- DIRECTOR a tenant-level assignment and no branch rows — that tenant-level row IS the
-- explicit assignment. This script does that below, for the demo director only.

BEGIN;

-- ════════════════════════════════════════════════════════════════════
-- 1. Role → permission
-- ════════════════════════════════════════════════════════════════════
--
--                    CREATE  READ  WRITE  READ_ASG  WRITE_ASG  LOOKUP
--   STAFF              x                     x          x         x     sales: takes on new
--                                                                       customers at their club,
--                                                                       edits only their own
--   LEADER             x      x      x                            x     runs a club
--   ACCOUNTANT                x                                         reads for transactions,
--                                                                       never edits
--   DIRECTOR           x      x      x                            x     tenant-wide (see above)
--   COACH                                    x                          only customers they train
--   ADMIN            (nothing)                                          no bypass, by design
--
-- ADMIN is absent from this list deliberately. It reaches whatever its rows say, and its rows
-- say nothing — the same rule as every other role.

INSERT INTO app_role_permissions (tenant_id, role_id, permission_id)
SELECT :tenant, r.id, p.id
FROM app_roles r
JOIN (VALUES
    ('STAFF',      'CUSTOMER_CREATE'),
    ('STAFF',      'CUSTOMER_READ_ASSIGNED'),
    ('STAFF',      'CUSTOMER_WRITE_ASSIGNED'),
    ('STAFF',      'CUSTOMER_LOOKUP'),

    ('LEADER',     'CUSTOMER_CREATE'),
    ('LEADER',     'CUSTOMER_READ'),
    ('LEADER',     'CUSTOMER_WRITE'),
    ('LEADER',     'CUSTOMER_LOOKUP'),

    ('ACCOUNTANT', 'CUSTOMER_READ'),

    ('DIRECTOR',   'CUSTOMER_CREATE'),
    ('DIRECTOR',   'CUSTOMER_READ'),
    ('DIRECTOR',   'CUSTOMER_WRITE'),
    ('DIRECTOR',   'CUSTOMER_LOOKUP'),

    ('COACH',      'CUSTOMER_READ_ASSIGNED'),

    -- ════════════════════════════════════════════════════════════════
    -- Khách tiềm năng (Lead) — mã từ V7, LEAD_VIEW_ASSIGNED từ V19
    -- ════════════════════════════════════════════════════════════════
    --
    -- Sale thấy lead GIAO CHO MÌNH (và khách của lead đó, qua phân công tự động khi giao);
    -- trưởng nhóm / giám đốc thấy cả CLB và giao lead cho sale. Sale tạo lead thì lead tự
    -- giao cho chính họ. LEAD_CREATE một mình KHÔNG cho thấy lead của người khác.
    ('STAFF',      'LEAD_CREATE'),
    ('STAFF',      'LEAD_VIEW_ASSIGNED'),

    ('LEADER',     'LEAD_CREATE'),
    ('LEADER',     'LEAD_VIEW'),
    ('LEADER',     'LEAD_ASSIGN'),

    ('DIRECTOR',   'LEAD_CREATE'),
    ('DIRECTOR',   'LEAD_VIEW'),
    ('DIRECTOR',   'LEAD_ASSIGN'),

    -- ════════════════════════════════════════════════════════════════
    -- Xác nhận thanh toán: Sale và PT được CHỦ ĐỘNG xác nhận
    -- ════════════════════════════════════════════════════════════════
    --
    -- Quyết định của chủ dự án (23/09): nút "Xác nhận đã thanh toán" trên màn hợp đồng do
    -- Sale (STAFF) hoặc PT (COACH) bấm, không phải chờ kế toán.
    --
    -- ĐÁNH ĐỔI, ghi ra để lần sau không ai phải đoán: báo cáo review xếp "người bán tự xác
    -- nhận đã thu tiền" ở mức P1, vì nó bỏ tách nhiệm giữa người bán và người giữ tiền. Bù
    -- lại bằng dấu vết — mỗi phiếu ghi received_by và confirmed_by riêng, audit log ghi ai
    -- bấm nút, và mốc Won gắn với đúng phiếu thu đó.
    --
    -- Muốn tách nhiệm trở lại: XOÁ hai dòng STAFF/COACH dưới đây. Không phải sửa code, không
    -- phải deploy. Đó là lý do quyền nằm ở dữ liệu chứ không phải trong một câu if.
    ('STAFF',      'PAYMENT_COLLECT'),
    ('STAFF',      'PAYMENT_CONFIRM'),
    ('COACH',      'PAYMENT_COLLECT'),
    ('COACH',      'PAYMENT_CONFIRM'),

    -- Kế toán và quản lý CLB vẫn giữ quyền tài chính đầy đủ.
    ('ACCOUNTANT', 'PAYMENT_COLLECT'),
    ('ACCOUNTANT', 'PAYMENT_CONFIRM'),
    ('ACCOUNTANT', 'FINANCE_WRITE'),
    ('LEADER',     'PAYMENT_COLLECT'),
    ('LEADER',     'PAYMENT_CONFIRM'),

    -- Cấp gói khi hợp đồng hoàn tất. MEMBER_MANAGE là mã MembershipGrantService kiểm.
    ('STAFF',      'MEMBER_MANAGE'),
    ('COACH',      'MEMBER_MANAGE'),
    ('LEADER',     'MEMBER_MANAGE'),
    ('DIRECTOR',   'MEMBER_MANAGE'),
    ('STAFF',      'MEMBER_VIEW'),
    ('COACH',      'MEMBER_VIEW'),
    ('LEADER',     'MEMBER_VIEW'),
    ('ACCOUNTANT', 'MEMBER_VIEW'),
    ('DIRECTOR',   'MEMBER_VIEW'),

    -- Lập hợp đồng và xem giá.
    ('STAFF',      'ORDER_CREATE'),
    ('COACH',      'ORDER_CREATE'),
    ('LEADER',     'ORDER_CREATE'),
    ('LEADER',     'SALES_WRITE'),
    ('DIRECTOR',   'SALES_WRITE'),

    -- Khuyến mãi: Sale/PT CHỌN được chương trình, chỉ quản lý CLB trở lên mới SỬA được.
    -- "Quyền áp dụng không đồng nghĩa quyền sửa chương trình."
    ('STAFF',      'PROMOTION_READ'),
    ('STAFF',      'PROMOTION_APPLY'),
    ('COACH',      'PROMOTION_READ'),
    ('COACH',      'PROMOTION_APPLY'),
    ('LEADER',     'PROMOTION_READ'),
    ('LEADER',     'PROMOTION_APPLY'),
    ('LEADER',     'PROMOTION_MANAGE'),
    ('DIRECTOR',   'PROMOTION_MANAGE'),

    -- Giảm giá NHẬP TAY là quyền riêng, KHÔNG cấp cho Sale/PT theo mặc định: nó đi vòng qua
    -- mọi cấu hình chương trình. Trần 30% vẫn áp cho người có quyền này.
    ('LEADER',     'CONTRACT_DISCOUNT_MANUAL'),
    ('DIRECTOR',   'CONTRACT_DISCOUNT_MANUAL')
  ) AS g(role_code, perm_code) ON g.role_code = r.code
JOIN permissions p ON p.code = g.perm_code
WHERE r.tenant_id = :tenant
ON CONFLICT (tenant_id, role_id, permission_id) DO NOTHING;

-- ════════════════════════════════════════════════════════════════════
-- 2. Make the demo director tenant-wide
-- ════════════════════════════════════════════════════════════════════
--
-- Drops DIRECTOR's per-branch rows so the tenant-level assignment is the only one, which is
-- what promotes it from BRANCH to TENANT scope. Only touches DIRECTOR, and only for this
-- tenant; STAFF / ACCOUNTANT / COACH / LEADER keep their branch confinement, which is the
-- whole point of the demo.
--
-- Reversible: re-insert the rows to put the director back inside their clubs.
DELETE FROM user_branch_roles ubr
USING app_roles r
WHERE ubr.role_id = r.id
  AND ubr.tenant_id = :tenant
  AND r.tenant_id = :tenant
  AND r.code = 'DIRECTOR';

COMMIT;

-- ════════════════════════════════════════════════════════════════════
-- Check: what each demo role now reaches
-- ════════════════════════════════════════════════════════════════════
SELECT r.code AS role, string_agg(p.code, ', ' ORDER BY p.code) AS permissions
FROM app_role_permissions arp
JOIN app_roles r ON r.id = arp.role_id
JOIN permissions p ON p.id = arp.permission_id
WHERE arp.tenant_id = :tenant AND p.code LIKE 'CUSTOMER%'
GROUP BY r.code
ORDER BY r.code;

-- Scope each demo user ends up with: BRANCH rows present => confined to them.
SELECT u.login,
       r.code AS role,
       CASE WHEN count(ubr.branch_id) = 0 THEN 'TENANT'
            ELSE 'BRANCH: ' || string_agg(DISTINCT b.code, ',') END AS scope
FROM users u
JOIN tenant_user_roles tur ON tur.user_id = u.id AND tur.tenant_id = u.tenant_id
JOIN app_roles r ON r.id = tur.role_id
LEFT JOIN user_branch_roles ubr ON ubr.user_id = u.id AND ubr.role_id = r.id
LEFT JOIN branches b ON b.id = ubr.branch_id
WHERE u.tenant_id = :tenant
GROUP BY u.login, r.code
ORDER BY u.login;

-- ════════════════════════════════════════════════════════════════════
-- V10 — màn Tài khoản: mồi ba grant ACCOUNT_* cho vai trò quản trị
-- ════════════════════════════════════════════════════════════════════
--
-- Migration V10 chỉ khai TỪ VỰNG (SchemaConformanceIT.migrationsGrantNothing chặn mọi
-- migration cấp quyền). Ngay sau khi chạy V10, chưa tài khoản nào gọi được /api/v1/accounts.
-- Đoạn dưới là bước mồi, chạy TAY, một lần, cho tenant :tenant.
--
-- Ba mã cố ý tách nhau. Muốn cho Giám đốc CLB mở tài khoản mà KHÔNG cho leo thang quyền thì
-- cấp ACCOUNT_VIEW + ACCOUNT_MANAGE cho DIRECTOR và giữ ACCOUNT_ROLE_ASSIGN ở riêng ADMIN.
BEGIN;

INSERT INTO app_role_permissions (tenant_id, role_id, permission_id)
SELECT :tenant, r.id, p.id
FROM app_roles r
JOIN permissions p ON p.code IN ('ACCOUNT_VIEW', 'ACCOUNT_MANAGE', 'ACCOUNT_ROLE_ASSIGN')
WHERE r.tenant_id = :tenant
  AND r.code = 'ADMIN'
  AND NOT EXISTS (
        SELECT 1 FROM app_role_permissions x
        WHERE x.tenant_id = :tenant AND x.role_id = r.id AND x.permission_id = p.id);

COMMIT;

-- Check: vai trò nào đang cầm quyền tài khoản.
SELECT r.code AS role, string_agg(p.code, ', ' ORDER BY p.code) AS account_permissions
FROM app_role_permissions arp
JOIN app_roles r ON r.id = arp.role_id
JOIN permissions p ON p.id = arp.permission_id
WHERE arp.tenant_id = :tenant AND p.code LIKE 'ACCOUNT\_%'
GROUP BY r.code
ORDER BY r.code;
