-- ============================================================
-- VFL CRM – Mock Seed Data (based on dotnet mock-server)
-- Aligned with actual Hibernate entity schema
-- ============================================================

-- ==================== TENANT ====================
INSERT INTO tenants (id, code, name, status, timezone, currency, settings, created_at, updated_at)
VALUES (1, 'VFL', 'VFL Fitness Vietnam', 'active', 'Asia/Ho_Chi_Minh', 'VND', '{}', NOW(), NOW())
ON CONFLICT (id) DO NOTHING;
SELECT setval(pg_get_serial_sequence('tenants', 'id'), 1, true);

-- ==================== BRANCHES ====================
INSERT INTO branches (id, tenant_id, code, name, address, timezone, is_active, created_at, updated_at)
VALUES
  (1, 1, 'Q1', 'VFL Quận 1', '123 Nguyễn Huệ, Q1, TPHCM', 'Asia/Ho_Chi_Minh', true, NOW(), NOW()),
  (2, 1, 'Q7', 'VFL Quận 7', '456 Nguyễn Thị Thập, Q7, TPHCM', 'Asia/Ho_Chi_Minh', true, NOW(), NOW())
ON CONFLICT (id) DO NOTHING;
SELECT setval(pg_get_serial_sequence('branches', 'id'), 2, true);

-- ==================== APP ROLES ====================
-- Entity: code, name only (no description, no is_system)
INSERT INTO app_roles (id, tenant_id, code, name, created_at, updated_at)
VALUES
  (1, 1, 'ADMIN',      'Admin',      NOW(), NOW()),
  (2, 1, 'DIRECTOR',   'Director',   NOW(), NOW()),
  (3, 1, 'MANAGER',    'Manager',    NOW(), NOW()),
  (4, 1, 'ACCOUNTANT', 'Accountant', NOW(), NOW()),
  (5, 1, 'LEADER',     'Leader',     NOW(), NOW()),
  (6, 1, 'STAFF',      'Staff',      NOW(), NOW()),
  (7, 1, 'COACH',      'Coach',      NOW(), NOW()),
  (8, 1, 'CTV',        'CTV',        NOW(), NOW())
ON CONFLICT (id) DO NOTHING;
SELECT setval(pg_get_serial_sequence('app_roles', 'id'), 8, true);

-- ==================== PERMISSIONS ====================
-- Table: permissions (not app_permissions). Columns: code, description. No tenant_id, no name.
INSERT INTO permissions (id, code, description, created_at, updated_at)
VALUES
  (1,  'LEAD_VIEW',           'Xem lead',                NOW(), NOW()),
  (2,  'LEAD_CREATE',         'Tạo lead',                NOW(), NOW()),
  (3,  'LEAD_ASSIGN',         'Phân bổ lead',            NOW(), NOW()),
  (4,  'ORDER_CREATE',        'Lập hợp đồng',            NOW(), NOW()),
  (5,  'ORDER_VERIFY',        'Xác minh hợp đồng',       NOW(), NOW()),
  (6,  'ORDER_PUBLISH',       'Phát hành hợp đồng',      NOW(), NOW()),
  (7,  'PAYMENT_COLLECT',     'Thu tiền',                 NOW(), NOW()),
  (8,  'PAYMENT_CONFIRM',     'Xác nhận thanh toán',      NOW(), NOW()),
  (9,  'MEMBER_VIEW',         'Xem hội viên',             NOW(), NOW()),
  (10, 'MEMBER_MANAGE',       'Quản lý hội viên',         NOW(), NOW()),
  (11, 'PRODUCT_VIEW',        'Xem sản phẩm',             NOW(), NOW()),
  (12, 'PRODUCT_MANAGE',      'Quản lý sản phẩm',         NOW(), NOW()),
  (13, 'PRODUCT_SET_FLOOR',   'Đặt giá sàn',              NOW(), NOW()),
  (14, 'EMPLOYEE_VIEW',       'Xem nhân viên',             NOW(), NOW()),
  (15, 'EMPLOYEE_MANAGE',     'Quản lý nhân viên',         NOW(), NOW()),
  (16, 'SCHEDULE_VIEW',       'Xem lịch',                  NOW(), NOW()),
  (17, 'SCHEDULE_MANAGE',     'Quản lý lịch',              NOW(), NOW()),
  (18, 'DASHBOARD_VIEW',      'Xem tổng quan',             NOW(), NOW()),
  (19, 'POS_OPERATE',         'Bán hàng tại quầy',         NOW(), NOW()),
  (20, 'POS_SUPERVISE',       'Giám sát ca',               NOW(), NOW()),
  (21, 'ACCESS_CHECKIN',      'Check-in hội viên',         NOW(), NOW()),
  (22, 'REPORT_VIEW',         'Xem báo cáo',               NOW(), NOW())
ON CONFLICT (id) DO NOTHING;
SELECT setval(pg_get_serial_sequence('permissions', 'id'), 22, true);

-- ==================== ROLE-PERMISSION MAPPING ====================
-- DIRECTOR: all
INSERT INTO app_role_permissions (tenant_id, role_id, permission_id)
SELECT 1, 2, p.id FROM permissions p
ON CONFLICT DO NOTHING;

-- ACCOUNTANT
INSERT INTO app_role_permissions (tenant_id, role_id, permission_id)
SELECT 1, 4, p.id FROM permissions p
WHERE p.code IN ('ORDER_VERIFY','ORDER_PUBLISH','PAYMENT_COLLECT','PAYMENT_CONFIRM','MEMBER_VIEW','PRODUCT_VIEW','DASHBOARD_VIEW')
ON CONFLICT DO NOTHING;

-- STAFF
INSERT INTO app_role_permissions (tenant_id, role_id, permission_id)
SELECT 1, 6, p.id FROM permissions p
WHERE p.code IN ('LEAD_VIEW','LEAD_CREATE','ORDER_CREATE','PAYMENT_COLLECT','MEMBER_VIEW','PRODUCT_VIEW','SCHEDULE_VIEW','POS_OPERATE','ACCESS_CHECKIN')
ON CONFLICT DO NOTHING;

-- COACH
INSERT INTO app_role_permissions (tenant_id, role_id, permission_id)
SELECT 1, 7, p.id FROM permissions p
WHERE p.code IN ('SCHEDULE_VIEW','SCHEDULE_MANAGE','MEMBER_VIEW')
ON CONFLICT DO NOTHING;

-- LEADER
INSERT INTO app_role_permissions (tenant_id, role_id, permission_id)
SELECT 1, 5, p.id FROM permissions p
WHERE p.code IN ('LEAD_VIEW','LEAD_CREATE','LEAD_ASSIGN','ORDER_CREATE','PAYMENT_COLLECT','MEMBER_VIEW','MEMBER_MANAGE','PRODUCT_VIEW','SCHEDULE_VIEW','SCHEDULE_MANAGE','POS_OPERATE','POS_SUPERVISE','DASHBOARD_VIEW')
ON CONFLICT DO NOTHING;

-- ==================== EMPLOYEES ====================
INSERT INTO employees (id, tenant_id, employee_code, home_branch_id, full_name, display_name, phone, email, employment_status, hire_date, created_at, updated_at)
VALUES
  (1, 1, 'NV0001', 1, 'Trần Sales',       'Sales',       '0903111222', 'sale@vfl.vn',       'active',    '2025-02-10', NOW(), NOW()),
  (2, 1, 'NV0002', 1, 'Lê Kế Toán',       'Kế Toán',     '0903222333', 'ketoan@vfl.vn',     'active',    '2024-06-01', NOW(), NOW()),
  (3, 1, 'NV0003', 1, 'Phạm Giám Đốc',    'Giám Đốc',    '0903333444', 'gd@vfl.vn',         'active',    '2023-01-15', NOW(), NOW()),
  (4, 1, 'NV0004', 1, 'Vũ Huấn Luyện',    'HLV Vũ',      '0903444555', 'hlv@vfl.vn',        'on_leave',  '2025-09-01', NOW(), NOW()),
  (5, 1, 'NV0005', 2, 'Đỗ Trưởng Nhóm',   'Leader Đỗ',   '0903555666', 'leader.q7@vfl.vn',  'active',    '2025-04-20', NOW(), NOW()),
  (6, 1, 'NV0006', 2, 'Bùi Cộng Tác',     'CTV Bùi',     '0903666777', 'ctv.q7@vfl.vn',     'terminated','2024-03-03', NOW(), NOW())
ON CONFLICT (id) DO NOTHING;
SELECT setval(pg_get_serial_sequence('employees', 'id'), 6, true);

-- ==================== USERS ====================
-- Password: 123456
INSERT INTO users (id, tenant_id, login, password_hash, is_active, employee_id, created_at, updated_at)
VALUES
  (1, 1, 'sale',    '$2a$10$UvcyygsvjScFPmBuSb75yOorn2SKAFdrPKWoQTvNEQs6kahnArngO', true, 1, NOW(), NOW()),
  (2, 1, 'ketoan',  '$2a$10$UvcyygsvjScFPmBuSb75yOorn2SKAFdrPKWoQTvNEQs6kahnArngO', true, 2, NOW(), NOW()),
  (3, 1, 'gd',      '$2a$10$UvcyygsvjScFPmBuSb75yOorn2SKAFdrPKWoQTvNEQs6kahnArngO', true, 3, NOW(), NOW()),
  (4, 1, 'hlv',     '$2a$10$UvcyygsvjScFPmBuSb75yOorn2SKAFdrPKWoQTvNEQs6kahnArngO', true, 4, NOW(), NOW()),
  (5, 1, 'leader',  '$2a$10$UvcyygsvjScFPmBuSb75yOorn2SKAFdrPKWoQTvNEQs6kahnArngO', true, 5, NOW(), NOW())
ON CONFLICT (id) DO NOTHING;
SELECT setval(pg_get_serial_sequence('users', 'id'), 5, true);

-- ==================== TENANT USER ROLES ====================
INSERT INTO tenant_user_roles (id, tenant_id, user_id, role_id, created_at)
VALUES
  (1, 1, 1, 6, NOW()),  -- sale    → STAFF
  (2, 1, 2, 4, NOW()),  -- ketoan  → ACCOUNTANT
  (3, 1, 3, 2, NOW()),  -- gd      → DIRECTOR
  (4, 1, 4, 7, NOW()),  -- hlv     → COACH
  (5, 1, 5, 5, NOW())   -- leader  → LEADER
ON CONFLICT (id) DO NOTHING;
SELECT setval(pg_get_serial_sequence('tenant_user_roles', 'id'), 5, true);

-- ==================== USER BRANCH ROLES ====================
INSERT INTO user_branch_roles (id, tenant_id, user_id, branch_id, role_id)
VALUES
  (1, 1, 1, 1, 6),  -- sale    @ Q1
  (2, 1, 2, 1, 4),  -- ketoan  @ Q1
  (3, 1, 2, 2, 4),  -- ketoan  @ Q7
  (4, 1, 3, 1, 2),  -- gd      @ Q1
  (5, 1, 3, 2, 2),  -- gd      @ Q7
  (6, 1, 4, 1, 7),  -- hlv     @ Q1
  (7, 1, 5, 2, 5)   -- leader  @ Q7
ON CONFLICT (id) DO NOTHING;
SELECT setval(pg_get_serial_sequence('user_branch_roles', 'id'), 7, true);

-- ==================== CUSTOMERS ====================
INSERT INTO customers (id, tenant_id, customer_code, full_name, phone, email, created_at, updated_at)
VALUES
  (1, 1, 'HV0001', 'Nguyễn Văn An',   '0901234567', 'an.nguyen@email.com',  '2025-03-04', NOW()),
  (2, 1, 'HV0002', 'Trần Thị Bình',   '0912345678', 'binh.tran@email.com',  '2026-01-20', NOW()),
  (3, 1, 'HV0003', 'Lê Minh Cường',   '0987654321', 'cuong.le@email.com',   '2024-11-02', NOW())
ON CONFLICT (id) DO NOTHING;
SELECT setval(pg_get_serial_sequence('customers', 'id'), 3, true);

-- ==================== PRODUCTS ====================
INSERT INTO products (id, tenant_id, code, name, product_type, revenue_category, is_active, created_at, updated_at)
VALUES
  (1, 1, 'GT12',      'Gói tập 12 tháng', 'membership_plan', 'membership', true, '2025-01-01', NOW()),
  (2, 1, 'GT01',      'Gói tập 1 tháng',  'membership_plan', 'membership', true, '2025-01-01', NOW()),
  (3, 1, 'PT10',      'PT 10 buổi',       'pt_package',      'pt',         true, '2025-01-01', NOW()),
  (4, 1, 'VE-NGAY',   'Vé tập ngày',      'day_pass',        'day_pass',   true, '2025-01-01', NOW()),
  (5, 1, 'VE-NHOM',   'Vé lớp nhóm',      'group_pass',      'group',      true, '2025-01-01', NOW()),
  (6, 1, 'NUOC-500',  'Nước suối 500ml',  'retail',          'retail',     true, '2025-01-01', NOW()),
  (7, 1, 'DIEN-GIAI', 'Nước điện giải',   'retail',          'retail',     true, '2025-01-01', NOW()),
  (8, 1, 'KHAN',      'Khăn tập',         'retail',          'retail',     true, '2025-01-01', NOW())
ON CONFLICT (id) DO NOTHING;
SELECT setval(pg_get_serial_sequence('products', 'id'), 8, true);

-- ==================== PRODUCT VERSIONS ====================
INSERT INTO product_versions (id, tenant_id, product_id, version_no, valid_from, list_price_gross, tax_rate, duration_months, duration_days, max_participants, activation_payment_ratio, cancel_cutoff_minutes, deduct_late_cancel, deduct_no_show, created_at, updated_at)
VALUES
  (1, 1, 1, 1, '2025-01-01', 12000000, 0, 12, 0, 1, 1, 0, false, false, NOW(), NOW()),
  (2, 1, 2, 1, '2025-01-01', 1200000,  0, 1,  0, 1, 1, 0, false, false, NOW(), NOW()),
  (3, 1, 3, 1, '2025-01-01', 5000000,  0, 0,  0, 1, 1, 0, false, false, NOW(), NOW()),
  (4, 1, 4, 1, '2025-01-01', 100000,   0, 0,  1, 1, 1, 0, false, false, NOW(), NOW()),
  (5, 1, 5, 1, '2025-01-01', 150000,   0, 0,  1, 1, 1, 0, false, false, NOW(), NOW()),
  (6, 1, 6, 1, '2025-01-01', 15000,    0, 0,  0, 1, 1, 0, false, false, NOW(), NOW()),
  (7, 1, 7, 1, '2025-01-01', 35000,    0, 0,  0, 1, 1, 0, false, false, NOW(), NOW()),
  (8, 1, 8, 1, '2025-01-01', 50000,    0, 0,  0, 1, 1, 0, false, false, NOW(), NOW())
ON CONFLICT (id) DO NOTHING;
SELECT setval(pg_get_serial_sequence('product_versions', 'id'), 8, true);

-- ==================== LEADS ====================
-- Lead: customer_id, branch_id, assigned_sale_id (employee FK), stage, opportunity_type
INSERT INTO leads (id, tenant_id, customer_id, branch_id, assigned_sale_id, stage, opportunity_type, created_at, updated_at)
VALUES
  (1, 1, 1, 1, 1, 'new',       'new_sale', '2026-08-15', NOW()),
  (2, 1, 2, 1, 1, 'contacted', 'new_sale', '2026-08-18', NOW()),
  (3, 1, 3, 2, 5, 'trial',     'new_sale', '2026-08-20', NOW())
ON CONFLICT (id) DO NOTHING;
SELECT setval(pg_get_serial_sequence('leads', 'id'), 3, true);

-- ==================== ORDERS ====================
INSERT INTO orders (id, tenant_id, customer_id, branch_id, order_no, channel, status, currency, notes, created_by, created_at, updated_at)
VALUES
  (1, 1, 1, 1, 'HD0001', 'in_store', 'draft',     'VND', 'Khách hẹn chuyển khoản trong tuần.', 1, '2026-08-20', NOW()),
  (2, 1, 2, 1, 'HD0002', 'in_store', 'completed', 'VND', NULL, 1, '2026-02-01', NOW()),
  (3, 1, 3, 1, 'HD0003', 'in_store', 'completed', 'VND', NULL, 1, '2026-08-21', NOW())
ON CONFLICT (id) DO NOTHING;
SELECT setval(pg_get_serial_sequence('orders', 'id'), 3, true);

-- ==================== ORDER ITEMS ====================
INSERT INTO order_items (id, tenant_id, order_id, line_no, product_version_id, description_snapshot, quantity, unit_price_gross, discount_rate, discount_amount, tax_rate, gross_amount, tax_amount, net_amount, is_gift, bonus_sessions, bonus_days, bonus_months, created_at, updated_at)
VALUES
  (1, 1, 1, 1, 1, 'Gói tập 12 tháng', 1, 12000000, 0, 0, 0, 12000000, 0, 12000000, false, 0, 0, 0, NOW(), NOW()),
  (2, 1, 2, 1, 2, 'Gói tập 1 tháng',  3, 1200000,  0, 0, 0, 3600000,  0, 3600000,  false, 0, 0, 0, NOW(), NOW()),
  (3, 1, 3, 1, 3, 'PT 10 buổi',       1, 5000000,  0, 0, 0, 5000000,  0, 5000000,  false, 0, 0, 0, NOW(), NOW())
ON CONFLICT (id) DO NOTHING;
SELECT setval(pg_get_serial_sequence('order_items', 'id'), 3, true);

-- ==================== PAYMENTS ====================
INSERT INTO payments (id, tenant_id, receipt_no, order_id, direction, method, status, amount, pos_fee, paid_at, received_by, idempotency_key, created_at, updated_at)
VALUES
  (1, 1, 'PT0001', 2, 'inbound', 'bank_transfer', 'confirmed', 3600000, 0, '2026-02-01T10:00:00+07', 1, 'seed-pt-001', NOW(), NOW()),
  (2, 1, 'PT0002', 3, 'inbound', 'cash',          'confirmed', 5000000, 0, '2026-08-21T09:30:00+07', 1, 'seed-pt-002', NOW(), NOW())
ON CONFLICT (id) DO NOTHING;
SELECT setval(pg_get_serial_sequence('payments', 'id'), 2, true);

-- ==================== MEMBERS ====================
INSERT INTO members (id, tenant_id, customer_id, member_code, home_branch_id, joined_at, status, notes, created_at, updated_at)
VALUES
  (1, 1, 1, 'HV-0001', 1, '2025-03-04T00:00:00+07', 'active',    'Hội viên VIP',                          NOW(), NOW()),
  (2, 1, 2, 'HV-0002', 1, '2026-01-20T00:00:00+07', 'active',    NULL,                                     NOW(), NOW()),
  (3, 1, 3, 'HV-0003', 2, '2024-11-02T00:00:00+07', 'frozen',    'Bảo lưu do đi công tác 2 tháng',         NOW(), NOW())
ON CONFLICT (id) DO NOTHING;
SELECT setval(pg_get_serial_sequence('members', 'id'), 3, true);

-- Update customers with gender and date_of_birth for better test data
UPDATE customers SET gender = 'nam',  date_of_birth = '1990-05-15' WHERE id = 1 AND gender IS NULL;
UPDATE customers SET gender = 'nu',   date_of_birth = '1995-08-22' WHERE id = 2 AND gender IS NULL;
UPDATE customers SET gender = 'nam',  date_of_birth = '1988-12-01' WHERE id = 3 AND gender IS NULL;

-- ==================== DONE ====================
-- Mock accounts (password: 123456):
--   sale     → STAFF       @ Q1
--   ketoan   → ACCOUNTANT  @ Q1+Q7
--   gd       → DIRECTOR    @ all
--   hlv      → COACH       @ Q1
--   leader   → LEADER      @ Q7

