-- =============================================================================
-- Vai trò và quyền theo SRS v1.0 (13/10/2026) — DỮ LIỆU, chạy tay cho từng tenant
--
--   psql ... -v ON_ERROR_STOP=1 -v tenant=1 -f tools/srs_vai_tro_quyen.sql
--
-- Cần V30 chạy trước (mã quyền SRS trong danh mục). Chạy lại được: chỉ THÊM, không xoá gì.
--
-- Bốn phần:
--   1. Tạo 6 vai trò mới: SALE, RECEPTION, CASHIER, CHIEF_ACCOUNTANT, PT_MANAGER, MARKETING.
--   2. TƯƠNG ĐƯƠNG — vai trò nào đang giữ mã cũ thì nhận thêm mã SRS thay thế nó, và vai trò
--      đang được code kiểm theo TÊN (ADMIN/DIRECTOR/MANAGER/LEADER) nhận mã SRS tương ứng.
--      Nhờ vậy khi service đổi sang kiểm mã SRS, không tài khoản nào mất quyền đang có.
--      Với mã bị TÁCH (CRM_WRITE -> LEAD_WORK, APPOINTMENT_MANAGE, VISIT_RECORD, TRIAL_CREATE)
--      bước này cấp ĐỦ các mã con: giữ nguyên hành vi hôm nay, thu hẹp là việc làm sau, có chủ ý.
--   3. MA TRẬN SRS mục 8.2 cho các vai trò có trong SRS (+ LEADER như Sale, thêm giao Lead).
--      Ma trận là đề xuất của BA, CHƯA được Ban điều hành duyệt (RV-G24).
--   4. CẦU NỐI — mã CŨ cho 6 vai trò mới, vì service còn kiểm mã cũ. Gỡ dần khi service đổi xong.
--      SALE KHÔNG nhận CRM_READ / CRM_WRITE: hai mã đó cho thấy MỌI lead của CLB (LeadActorResolver),
--      còn Sale chỉ được thấy lead giao cho mình (LEAD_VIEW_ASSIGNED).
--   Bảng tương đương ở phần 2a trùng với MaQuyenSrs.java (backend tự suy y hệt khi đăng nhập).
--
-- KHÔNG cấp: các mã 'Sau GĐ 5'.
-- Đợt C (16/10, họp 15/10 sửa QĐ2 — giảm tay theo hạn mức): cần V35 (DISCOUNT_MANUAL / _APPROVE_L1 / _APPROVE_L2).
--   DISCOUNT_MANUAL: Sale, Leader, Quản lý CLB; DISCOUNT_APPROVE_L1: Quản lý CLB; DISCOUNT_APPROVE_L2: Ban điều hành
--   (DIRECTOR, CEO). Mã cũ CONTRACT_DISCOUNT_MANUAL tương đương DISCOUNT_MANUAL (phần 2a).
-- STAFF và CTV chỉ nhận phần 2; chuyển tài khoản STAFF sang SALE / RECEPTION / CASHIER là bước riêng.
-- =============================================================================

\set ON_ERROR_STOP on
BEGIN;

-- 0. Danh mục phải có mã SRS (V30)
DO $$ BEGIN
    IF NOT EXISTS (SELECT 1 FROM permissions WHERE code = 'LEAD_WORK') THEN
        RAISE EXCEPTION 'Chưa chạy V30__srs_v1_ma_quyen.sql — danh mục chưa có mã SRS.';
    END IF;
END $$;

-- 1. Vai trò mới
INSERT INTO app_roles (tenant_id, code, name, created_at, updated_at)
SELECT :tenant, v.code, v.name, now(), now()
  FROM (VALUES
        ('SALE', 'Sale'),
        ('RECEPTION', 'Lễ tân'),
        ('CASHIER', 'Thu ngân'),
        ('CHIEF_ACCOUNTANT', 'Kế toán trưởng'),
        ('PT_MANAGER', 'Quản lý PT'),
        ('MARKETING', 'Marketing')
       ) AS v(code, name)
 WHERE NOT EXISTS (SELECT 1 FROM app_roles r WHERE r.tenant_id = :tenant AND r.code = v.code);

CREATE TEMP TABLE _srs_cap (vai_tro text, ma text, phan text) ON COMMIT DROP;

-- 2b. Tương đương: code đang kiểm TÊN vai trò (LichPtService, XepCaService, ClbService, Voucher)
INSERT INTO _srs_cap (vai_tro, ma, phan) VALUES
  ('ADMIN',    'PT_SESSION_OVERRIDE',   '2b'),
  ('DIRECTOR', 'PT_SESSION_OVERRIDE',   '2b'),
  ('CEO',      'PT_SESSION_OVERRIDE',   '2b'),
  ('MANAGER',  'PT_SESSION_OVERRIDE',   '2b'),
  ('ADMIN',    'SETTINGS_MANAGE',       '2b'),
  ('DIRECTOR', 'SETTINGS_MANAGE',       '2b'),
  ('CEO',      'SETTINGS_MANAGE',       '2b'),
  ('ADMIN',    'PT_SCHEDULE_MANAGE',    '2b'),
  ('DIRECTOR', 'PT_SCHEDULE_MANAGE',    '2b'),
  ('CEO',      'PT_SCHEDULE_MANAGE',    '2b'),
  ('MANAGER',  'PT_SCHEDULE_MANAGE',    '2b'),
  ('LEADER',   'PT_SCHEDULE_MANAGE',    '2b'),
  ('ADMIN',    'STAFF_MANAGE',          '2b'),
  ('DIRECTOR', 'STAFF_MANAGE',          '2b'),
  ('CEO',      'STAFF_MANAGE',          '2b'),
  ('MANAGER',  'STAFF_MANAGE',          '2b'),
  ('ADMIN',    'CLUB_MANAGE',           '2b'),
  ('ADMIN',    'VOUCHER_MANAGE',        '2b'),
  ('DIRECTOR', 'VOUCHER_MANAGE',        '2b'),
  ('CEO',      'VOUCHER_MANAGE',        '2b'),
  ('MANAGER',  'VOUCHER_MANAGE',        '2b');

-- 3. Ma trận SRS mục 8.2
INSERT INTO _srs_cap (vai_tro, ma, phan) VALUES
  ('ACCOUNTANT',       'CUSTOMER_VIEW_FULL',          '3'),
  ('ACCOUNTANT',       'PAYMENT_CONFIRM',             '3'),
  ('ACCOUNTANT',       'REFUND_PAY',                  '3'),
  ('ACCOUNTANT',       'SHIFT_RECONCILE',             '3'),
  ('ACCOUNTANT',       'REPORT_FINANCE',              '3'),
  ('ADMIN',            'COMPANY_SUPPORT_GRANT',       '3'),
  ('ADMIN',            'CLUB_MANAGE',                 '3'),
  ('ADMIN',            'USER_ROLE_MANAGE',            '3'),
  ('ADMIN',            'ROLE_PERMISSION_MANAGE',      '3'),  -- V45: màn Vai trò & quyền
  ('ADMIN',            'AUDIT_VIEW',                  '3'),
  ('ADMIN',            'SETTINGS_MANAGE',             '3'),
  ('ADMIN',            'DATA_IMPORT',                 '3'),
  ('ADMIN',            'PRODUCT_MANAGE',              '3'),
  ('ADMIN',            'PRICE_MANAGE',                '3'),
  ('ADMIN',            'PROMOTION_MANAGE',            '3'),
  ('ADMIN',            'STAFF_MANAGE',                '3'),
  ('ADMIN',            'STAFF_OFFBOARD',              '3'),
  ('CASHIER',          'CUSTOMER_SEARCH',             '3'),
  ('CASHIER',          'CUSTOMER_VIEW_FULL',          '3'),
  ('CASHIER',          'PAYMENT_COLLECT',             '3'),
  ('CASHIER',          'PAYMENT_CONFIRM_CASH',        '3'),
  ('CASHIER',          'RECEIPT_PRINT',               '3'),
  ('CASHIER',          'PAYMENT_VOID_REQUEST',        '3'),
  ('CASHIER',          'REFUND_PAY',                  '3'),
  ('CASHIER',          'SHIFT_OPEN_CLOSE',            '3'),
  ('CASHIER',          'CREDIT_APPLY',                '3'),
  ('CEO',              'AUDIT_VIEW',                  '3'),
  ('CEO',              'REFUND_APPROVE_EXEC',         '3'),
  ('CEO',              'DISCOUNT_APPROVE_L2',         '3'),
  ('CEO',              'REPORT_FINANCE',              '3'),
  ('CEO',              'REPORT_OPERATION',            '3'),
  ('CEO',              'REPORT_SALES',                '3'),
  ('CEO',              'REPORT_CONTROL',              '3'),
  ('CHIEF_ACCOUNTANT', 'CUSTOMER_VIEW_FULL',          '3'),
  ('CHIEF_ACCOUNTANT', 'PAYMENT_CONFIRM',             '3'),
  ('CHIEF_ACCOUNTANT', 'DEBT_ADJUST_APPROVE',         '3'),
  ('CHIEF_ACCOUNTANT', 'REFUND_APPROVE',              '3'),
  ('CHIEF_ACCOUNTANT', 'REPORT_FINANCE',              '3'),
  ('COACH',            'CUSTOMER_SEARCH',             '3'),
  ('COACH',            'LEAD_WORK',                   '3'),
  ('COACH',            'BOOKING_VIEW',                '3'),
  ('COACH',            'BOOKING_CREATE',              '3'),
  ('COACH',            'BOOKING_CONFIRM',             '3'),
  ('COACH',            'BOOKING_RESCHEDULE',          '3'),
  ('COACH',            'BOOKING_CANCEL',              '3'),
  ('COACH',            'BOOKING_CANCEL_BY_PT',        '3'),
  ('COACH',            'PT_SESSION_CONFIRM',          '3'),
  ('COACH',            'PT_SCHEDULE_MANAGE',          '3'),
  ('DIRECTOR',         'AUDIT_VIEW',                  '3'),
  ('DIRECTOR',         'REFUND_APPROVE_EXEC',         '3'),
  ('DIRECTOR',         'DISCOUNT_APPROVE_L2',         '3'),
  ('DIRECTOR',         'REPORT_FINANCE',              '3'),
  ('DIRECTOR',         'REPORT_OPERATION',            '3'),
  ('DIRECTOR',         'REPORT_SALES',                '3'),
  ('DIRECTOR',         'REPORT_CONTROL',              '3'),
  ('LEADER',           'CUSTOMER_CREATE',             '3'),
  ('LEADER',           'CUSTOMER_EDIT',               '3'),
  ('LEADER',           'CUSTOMER_SEARCH',             '3'),
  ('LEADER',           'CUSTOMER_VIEW_FULL',          '3'),
  ('LEADER',           'LEAD_CREATE',                 '3'),
  ('LEADER',           'LEAD_ASSIGN',                 '3'),
  ('LEADER',           'LEAD_WORK',                   '3'),
  ('LEADER',           'APPOINTMENT_MANAGE',          '3'),
  ('LEADER',           'VISIT_RECORD',                '3'),
  ('LEADER',           'TRIAL_CREATE',                '3'),
  ('LEADER',           'ORDER_CREATE',                '3'),
  ('LEADER',           'ORDER_CONFIRM',               '3'),
  ('LEADER',           'DISCOUNT_MANUAL',             '3'),
  ('LEADER',           'ORDER_CANCEL_DRAFT',          '3'),
  ('LEADER',           'VOUCHER_APPLY',               '3'),
  ('LEADER',           'CONTRACT_MANAGE',             '3'),
  ('LEADER',           'SALES_SPLIT_PROPOSE',         '3'),
  ('LEADER',           'PAYMENT_COLLECT',             '3'),
  ('LEADER',           'INSTALLMENT_CREATE',          '3'),
  ('LEADER',           'PACKAGE_CHANGE_REQUEST',      '3'),
  ('LEADER',           'BOOKING_VIEW',                '3'),
  ('LEADER',           'REPORT_SALES',                '3'),
  ('MANAGER',          'CUSTOMER_CREATE',             '3'),
  ('MANAGER',          'CUSTOMER_EDIT',               '3'),
  ('MANAGER',          'CUSTOMER_NAME_EDIT_APPROVE',  '3'),
  ('MANAGER',          'CUSTOMER_SEARCH',             '3'),
  ('MANAGER',          'CUSTOMER_VIEW_FULL',          '3'),
  ('MANAGER',          'CUSTOMER_DEACTIVATE',         '3'),
  ('MANAGER',          'LEAD_CREATE',                 '3'),
  ('MANAGER',          'LEAD_ASSIGN',                 '3'),
  ('MANAGER',          'LEAD_WORK',                   '3'),
  ('MANAGER',          'ORDER_CANCEL_CONFIRMED',      '3'),
  ('MANAGER',          'VOUCHER_MANAGE',              '3'),
  ('MANAGER',          'DISCOUNT_MANUAL',             '3'),
  ('MANAGER',          'DISCOUNT_APPROVE_L1',         '3'),
  ('MANAGER',          'SALES_SPLIT_APPROVE',         '3'),
  ('MANAGER',          'PAYMENT_VOID_APPROVE',        '3'),
  ('MANAGER',          'DEBT_ADJUST_REQUEST',         '3'),
  ('MANAGER',          'REFUND_REQUEST',              '3'),
  ('MANAGER',          'SHIFT_RECONCILE',             '3'),
  ('MANAGER',          'PACKAGE_CHANGE_REQUEST',      '3'),
  ('MANAGER',          'PACKAGE_CHANGE_APPROVE',      '3'),
  ('MANAGER',          'PACKAGE_CHANGE_APPLY',        '3'),
  ('MANAGER',          'PACKAGE_EXTEND_APPROVE',      '3'),
  ('MANAGER',          'CHECKIN_OVERRIDE',            '3'),
  ('MANAGER',          'CHECKIN_BACKFILL',            '3'),
  ('MANAGER',          'PT_SESSION_ADJUST_APPROVE',   '3'),
  ('MANAGER',          'STAFF_MANAGE',                '3'),
  ('MANAGER',          'STAFF_OFFBOARD',              '3'),
  ('MANAGER',          'REPORT_FINANCE',              '3'),
  ('MANAGER',          'REPORT_OPERATION',            '3'),
  ('MANAGER',          'REPORT_SALES',                '3'),
  ('MARKETING',        'PROMOTION_MANAGE',            '3'),
  ('MARKETING',        'VOUCHER_MANAGE',              '3'),
  ('PT_MANAGER',       'CUSTOMER_SEARCH',             '3'),
  ('PT_MANAGER',       'CUSTOMER_VIEW_FULL',          '3'),
  ('PT_MANAGER',       'PT_ASSIGN',                   '3'),
  ('PT_MANAGER',       'PT_SESSION_ADJUST_REQUEST',   '3'),
  ('PT_MANAGER',       'PT_PACKAGE_EXTEND',           '3'),
  ('PT_MANAGER',       'BOOKING_VIEW',                '3'),
  ('PT_MANAGER',       'BOOKING_RESCHEDULE',          '3'),
  ('PT_MANAGER',       'BOOKING_CANCEL_BY_PT',        '3'),
  ('PT_MANAGER',       'PT_SESSION_OVERRIDE',         '3'),
  ('PT_MANAGER',       'PT_SCHEDULE_MANAGE',          '3'),
  ('PT_MANAGER',       'REPORT_OPERATION',            '3'),
  ('RECEPTION',        'CUSTOMER_CREATE',             '3'),
  ('RECEPTION',        'CUSTOMER_EDIT',               '3'),
  ('RECEPTION',        'CUSTOMER_SEARCH',             '3'),
  ('RECEPTION',        'CUSTOMER_VIEW_FULL',          '3'),
  ('RECEPTION',        'LEAD_CREATE',                 '3'),
  ('RECEPTION',        'APPOINTMENT_MANAGE',          '3'),
  ('RECEPTION',        'VISIT_RECORD',                '3'),
  ('RECEPTION',        'TRIAL_CREATE',                '3'),
  ('RECEPTION',        'ORDER_CREATE',                '3'),
  ('RECEPTION',        'ORDER_CONFIRM',               '3'),
  ('RECEPTION',        'ORDER_CANCEL_DRAFT',          '3'),
  ('RECEPTION',        'VOUCHER_APPLY',               '3'),
  ('RECEPTION',        'CONTRACT_MANAGE',             '3'),
  ('RECEPTION',        'PAYMENT_COLLECT',             '3'),
  ('RECEPTION',        'PAYMENT_CONFIRM_CASH',        '3'),
  ('RECEPTION',        'INSTALLMENT_CREATE',          '3'),
  ('RECEPTION',        'RECEIPT_PRINT',               '3'),
  ('RECEPTION',        'PAYMENT_VOID_REQUEST',        '3'),
  ('RECEPTION',        'SHIFT_OPEN_CLOSE',            '3'),
  ('RECEPTION',        'CREDIT_APPLY',                '3'),
  ('RECEPTION',        'PACKAGE_CHANGE_REQUEST',      '3'),
  ('RECEPTION',        'PACKAGE_CHANGE_APPLY',        '3'),
  ('RECEPTION',        'PACKAGE_CHANGE_APPROVE',      '3'),
  ('RECEPTION',        'PACKAGE_CHANGE_SELF_APPROVE', '3'),
  ('MANAGER',          'PACKAGE_CHANGE_SELF_APPROVE', '3'),
  ('DIRECTOR',         'PACKAGE_CHANGE_APPROVE',      '3'),
  ('DIRECTOR',         'PACKAGE_CHANGE_SELF_APPROVE', '3'),
  ('ADMIN',            'PACKAGE_CHANGE_SELF_APPROVE', '3'),
  ('RECEPTION',        'PACKAGE_RESUME',              '3'),
  ('RECEPTION',        'CHECKIN_PERFORM',             '3'),
  ('RECEPTION',        'CHECKIN_BACKFILL',            '3'),
  ('RECEPTION',        'BOOKING_VIEW',                '3'),
  ('RECEPTION',        'BOOKING_CREATE',              '3'),
  ('RECEPTION',        'BOOKING_RESCHEDULE',          '3'),
  ('RECEPTION',        'BOOKING_CANCEL',              '3'),
  ('RECEPTION',        'BOOKING_CANCEL_BY_PT',        '3'),
  ('SALE',             'CUSTOMER_CREATE',             '3'),
  ('SALE',             'CUSTOMER_EDIT',               '3'),
  ('SALE',             'CUSTOMER_SEARCH',             '3'),
  ('SALE',             'CUSTOMER_VIEW_FULL',          '3'),
  ('SALE',             'LEAD_CREATE',                 '3'),
  ('SALE',             'LEAD_WORK',                   '3'),
  ('SALE',             'APPOINTMENT_MANAGE',          '3'),
  ('SALE',             'VISIT_RECORD',                '3'),
  ('SALE',             'TRIAL_CREATE',                '3'),
  ('SALE',             'ORDER_CREATE',                '3'),
  ('SALE',             'ORDER_CONFIRM',               '3'),
  ('SALE',             'ORDER_CANCEL_DRAFT',          '3'),
  ('SALE',             'VOUCHER_APPLY',               '3'),
  ('SALE',             'DISCOUNT_MANUAL',             '3'),
  ('SALE',             'CONTRACT_MANAGE',             '3'),
  ('SALE',             'SALES_SPLIT_PROPOSE',         '3'),
  ('SALE',             'PAYMENT_COLLECT',             '3'),
  ('SALE',             'INSTALLMENT_CREATE',          '3'),
  ('SALE',             'PACKAGE_CHANGE_REQUEST',      '3'),
  ('SALE',             'BOOKING_VIEW',                '3'),
  ('SALE',             'REPORT_SALES',                '3');

-- 4. Cầu nối mã cũ cho vai trò mới
INSERT INTO _srs_cap (vai_tro, ma, phan) VALUES
  ('SALE',             'LEAD_VIEW_ASSIGNED',        '4'),
  ('SALE',             'CUSTOMER_LOOKUP',           '4'),
  ('SALE',             'CUSTOMER_READ_ASSIGNED',    '4'),
  ('SALE',             'CUSTOMER_WRITE_ASSIGNED',   '4'),
  ('SALE',             'CONTRACT_VIEW',             '4'),
  ('SALE',             'CONTRACT_CREATE',           '4'),
  ('SALE',             'CONTRACT_CONFIRM',          '4'),
  ('SALE',             'PRODUCT_VIEW',              '4'),
  ('SALE',             'PROMOTION_READ',            '4'),
  ('SALE',             'PROMOTION_APPLY',           '4'),
  ('SALE',             'MEMBER_VIEW',               '4'),
  ('SALE',             'MEMBER_MANAGE',             '4'),
  ('SALE',             'REPORT_VIEW',               '4'),
  ('RECEPTION',        'CRM_READ',                  '4'),
  ('RECEPTION',        'CRM_WRITE',                 '4'),
  ('RECEPTION',        'LEAD_VIEW',                 '4'),
  ('RECEPTION',        'CUSTOMER_LOOKUP',           '4'),
  ('RECEPTION',        'CUSTOMER_READ',             '4'),
  ('RECEPTION',        'CUSTOMER_WRITE',            '4'),
  ('RECEPTION',        'CONTRACT_VIEW',             '4'),
  ('RECEPTION',        'CONTRACT_CREATE',           '4'),
  ('RECEPTION',        'CONTRACT_CONFIRM',          '4'),
  ('RECEPTION',        'PRODUCT_VIEW',              '4'),
  ('RECEPTION',        'PROMOTION_READ',            '4'),
  ('RECEPTION',        'PROMOTION_APPLY',           '4'),
  ('RECEPTION',        'PAYMENT_CONFIRM',           '4'),
  ('RECEPTION',        'POS_OPERATE',               '4'),
  ('RECEPTION',        'ACCESS_CHECKIN',            '4'),
  ('RECEPTION',        'MEMBER_VIEW',               '4'),
  ('RECEPTION',        'MEMBER_MANAGE',             '4'),
  ('RECEPTION',        'MEMBERSHIP_CHANGE_APPLY',   '4'),
  ('RECEPTION',        'MEMBERSHIP_USAGE_READ',     '4'),
  ('CASHIER',          'CUSTOMER_LOOKUP',           '4'),
  ('CASHIER',          'CUSTOMER_READ',             '4'),
  ('CASHIER',          'CONTRACT_VIEW',             '4'),
  ('CASHIER',          'PRODUCT_VIEW',              '4'),
  ('CASHIER',          'PAYMENT_CONFIRM',           '4'),
  ('CASHIER',          'POS_OPERATE',               '4'),
  ('CASHIER',          'MEMBER_VIEW',               '4'),
  ('CHIEF_ACCOUNTANT', 'CUSTOMER_LOOKUP',           '4'),
  ('CHIEF_ACCOUNTANT', 'CUSTOMER_READ',             '4'),
  ('CHIEF_ACCOUNTANT', 'CONTRACT_VIEW',             '4'),
  ('CHIEF_ACCOUNTANT', 'CONTRACT_CONFIRM',          '4'),
  ('CHIEF_ACCOUNTANT', 'PROMOTION_READ',            '4'),
  ('CHIEF_ACCOUNTANT', 'PAYMENT_CONFIRM',           '4'),
  ('CHIEF_ACCOUNTANT', 'FINANCE_WRITE',             '4'),
  ('CHIEF_ACCOUNTANT', 'MEMBER_VIEW',               '4'),
  ('CHIEF_ACCOUNTANT', 'MEMBER_FINANCE_READ',       '4'),
  ('CHIEF_ACCOUNTANT', 'RECONCILIATION_VIEW',       '4'),
  ('PT_MANAGER',       'CUSTOMER_LOOKUP',           '4'),
  ('PT_MANAGER',       'CUSTOMER_READ',             '4'),
  ('PT_MANAGER',       'CONTRACT_VIEW',             '4'),
  -- Đợt C (16/10): Quản lý CLB huỷ đơn đã chốt (ORD-03), duyệt giảm tay (ORD-01); Kế toán xác minh / phát hành
  -- (PAY-07) — cả hai đọc lại hợp đồng sau lệnh, nên cần mã xem hợp đồng service đang kiểm.
  ('MANAGER',          'CONTRACT_VIEW',             '4'),
  ('ACCOUNTANT',       'CONTRACT_VIEW',             '4'),
  ('PT_MANAGER',       'MEMBER_VIEW',               '4'),
  ('PT_MANAGER',       'MEMBER_MANAGE',             '4'),
  ('PT_MANAGER',       'MEMBERSHIP_USAGE_READ',     '4'),
  ('PT_MANAGER',       'MEMBERSHIP_USAGE_ADJUST',   '4'),
  ('PT_MANAGER',       'EMPLOYEE_VIEW',             '4'),
  ('MARKETING',        'PRODUCT_VIEW',              '4'),
  ('MARKETING',        'PROMOTION_READ',            '4'),
  ('MARKETING',        'PROMOTION_MANAGE',          '4');
-- 3b. SRS v2.2 — sau demo 24/10/2026 (cần V46):
--   * Người thu xác nhận ngay (PAY-07 sửa): Sale, Lễ tân, Thu ngân giữ PAYMENT_COLLECT + PAYMENT_CONFIRM — kế toán
--     không còn là bước chờ, cuối tháng đối soát bằng PAYMENT_RECONCILE_MONTH (PAY-23).
--   * Lớp nhóm: CLASS_MANAGE cho Quản lý CLB / quản trị; CLASS_BOOK cho Lễ tân, Sale, Quản lý CLB.
--   * Báo cáo chốt ngày (RPT-09) dùng REPORT_OPERATION / REPORT_FINANCE / REPORT_SALES đã có.
INSERT INTO _srs_cap (vai_tro, ma, phan) VALUES
  ('SALE',             'PAYMENT_COLLECT',             '3b'),
  ('SALE',             'PAYMENT_CONFIRM',             '3b'),
  ('SALE',             'RECEIPT_PRINT',               '3b'),
  ('RECEPTION',        'PAYMENT_COLLECT',             '3b'),
  ('RECEPTION',        'RECEIPT_PRINT',               '3b'),
  ('CASHIER',          'PAYMENT_COLLECT',             '3b'),
  ('CASHIER',          'RECEIPT_PRINT',               '3b'),
  ('ACCOUNTANT',       'PAYMENT_RECONCILE_MONTH',     '3b'),
  ('CHIEF_ACCOUNTANT', 'PAYMENT_RECONCILE_MONTH',     '3b'),
  ('ADMIN',            'PAYMENT_RECONCILE_MONTH',     '3b'),
  ('ADMIN',            'CLASS_MANAGE',                '3b'),
  ('DIRECTOR',         'CLASS_MANAGE',                '3b'),
  ('MANAGER',          'CLASS_MANAGE',                '3b'),
  ('ADMIN',            'CLASS_BOOK',                  '3b'),
  ('MANAGER',          'CLASS_BOOK',                  '3b'),
  ('RECEPTION',        'CLASS_BOOK',                  '3b'),
  ('SALE',             'CLASS_BOOK',                  '3b');

-- 2a. Tương đương: giữ mã cũ -> nhận mã SRS. Chạy SAU phần 2b/3 và đọc cả những gì vừa thêm,
--     với bảng tương đương đã đóng bắc cầu, nên một lần chạy là đủ — chạy lại không nới thêm.
INSERT INTO _srs_cap (vai_tro, ma, phan)
SELECT DISTINCT g.vai_tro, td.ma_srs, '2a'
  FROM (SELECT r.code AS vai_tro, p.code AS ma
          FROM app_role_permissions rp
          JOIN app_roles r   ON r.id = rp.role_id AND r.tenant_id = :tenant
          JOIN permissions p ON p.id = rp.permission_id
         WHERE rp.tenant_id = :tenant
        UNION
        SELECT vai_tro, ma FROM _srs_cap) AS g
  JOIN (VALUES
        ('ACCESS_CHECKIN',             'BOOKING_CANCEL'),
        ('ACCESS_CHECKIN',             'BOOKING_CONFIRM'),
        ('ACCESS_CHECKIN',             'BOOKING_CREATE'),
        ('ACCESS_CHECKIN',             'BOOKING_RESCHEDULE'),
        ('ACCESS_CHECKIN',             'CHECKIN_PERFORM'),
        ('ACCOUNT_ROLE_ASSIGN',        'USER_ROLE_MANAGE'),
        ('BRANCH_MANAGE',              'CLUB_MANAGE'),
        ('CATALOG_MANAGE',             'PRICE_MANAGE'),
        ('CATALOG_MANAGE',             'PRODUCT_MANAGE'),
        ('CATALOG_MANAGE',             'VOUCHER_MANAGE'),
        ('CONTRACT_CONFIRM',           'ORDER_CONFIRM'),
        ('CONTRACT_CREATE',            'CONTRACT_MANAGE'),
        ('CONTRACT_CREATE',            'ORDER_CANCEL_DRAFT'),
        ('CONTRACT_CREATE',            'ORDER_CREATE'),
        ('CONTRACT_CREATE',            'VOUCHER_APPLY'),
        ('CONTRACT_DISCOUNT_MANUAL',   'DISCOUNT_MANUAL'),
        ('CRM_WRITE',                  'APPOINTMENT_MANAGE'),
        ('CRM_WRITE',                  'LEAD_WORK'),
        ('CRM_WRITE',                  'TRIAL_CREATE'),
        ('CRM_WRITE',                  'VISIT_RECORD'),
        ('CUSTOMER_LOOKUP',            'CUSTOMER_SEARCH'),
        ('CUSTOMER_READ',              'CUSTOMER_VIEW_FULL'),
        ('CUSTOMER_WRITE',             'CUSTOMER_EDIT'),
        ('CUSTOMER_WRITE_ASSIGNED',    'CUSTOMER_EDIT'),
        ('EMPLOYEE_MANAGE',            'STAFF_MANAGE'),
        ('FINANCE_WRITE',              'PAYMENT_COLLECT'),
        ('FINANCE_WRITE',              'PAYMENT_VOID_REQUEST'),
        ('FINANCE_WRITE',              'REFUND_PAY'),
        ('FINANCE_WRITE',              'REFUND_REQUEST'),
        ('HR_MANAGE',                  'STAFF_MANAGE'),
        ('MEMBERSHIP_CHANGE_APPLY',    'PACKAGE_CHANGE_APPLY'),
        ('MEMBERSHIP_CHANGE_APPROVE',  'PACKAGE_CHANGE_APPROVE'),
        ('MEMBERSHIP_CHANGE_APPROVE',  'PACKAGE_EXTEND_APPROVE'),
        ('MEMBERSHIP_USAGE_ADJUST',    'PT_SESSION_ADJUST_REQUEST'),
        ('MEMBER_CONTACT_READ',        'CUSTOMER_VIEW_FULL'),
        ('MEMBER_FINANCE_READ',        'REPORT_FINANCE'),
        ('MEMBER_MANAGE',              'BOOKING_CANCEL'),
        ('MEMBER_MANAGE',              'BOOKING_CONFIRM'),
        ('MEMBER_MANAGE',              'BOOKING_CREATE'),
        ('MEMBER_MANAGE',              'BOOKING_RESCHEDULE'),
        ('MEMBER_MANAGE',              'PACKAGE_CHANGE_REQUEST'),
        ('MEMBER_MANAGE',              'PACKAGE_RESUME'),
        ('MEMBER_MANAGE',              'PT_ASSIGN'),
        ('MEMBER_VIEW',                'BOOKING_VIEW'),
        ('ORDER_CREATE',               'VOUCHER_APPLY'),
        ('PAYMENT_CONFIRM',            'PAYMENT_CONFIRM_CASH'),
        ('POS_OPERATE',                'SHIFT_OPEN_CLOSE'),
        ('POS_OPERATE',                'VOUCHER_APPLY'),
        ('PRODUCT_MANAGE',             'PRICE_MANAGE'),
        ('PRODUCT_MANAGE',             'VOUCHER_MANAGE'),
        ('RECONCILIATION_VIEW',        'REPORT_FINANCE'),
        ('REPORT_VIEW',                'REPORT_SALES'),
        ('SALES_WRITE',                'ORDER_CONFIRM'),
        ('SALES_WRITE',                'ORDER_CREATE'),
        ('SALES_WRITE',                'VOUCHER_APPLY')
       ) AS td(ma_cu, ma_srs) ON td.ma_cu = g.ma
   -- Vai trò mới lấy mã SRS từ ma trận (phần 3), KHÔNG suy từ mã cầu nối của phần 4 —
   -- nếu không, lần chạy thứ hai sẽ nới quyền của chúng (CRM_WRITE -> cả bốn mã con...).
 WHERE g.vai_tro NOT IN ('SALE', 'RECEPTION', 'CASHIER', 'CHIEF_ACCOUNTANT', 'PT_MANAGER', 'MARKETING');


-- Mã nào không có trong danh mục thì dừng (sai chính tả, quên migration)
DO $$
DECLARE thieu text;
BEGIN
    SELECT string_agg(DISTINCT c.ma, ', ') INTO thieu
      FROM _srs_cap c WHERE NOT EXISTS (SELECT 1 FROM permissions p WHERE p.code = c.ma);
    IF thieu IS NOT NULL THEN
        RAISE EXCEPTION 'Mã quyền không có trong danh mục: %', thieu;
    END IF;
END $$;

-- Vai trò SRS chưa có trong tenant (MANAGER, CEO...) thì bỏ qua, chỉ báo
SELECT DISTINCT c.vai_tro AS vai_tro_chua_co_trong_tenant
  FROM _srs_cap c
 WHERE NOT EXISTS (SELECT 1 FROM app_roles r WHERE r.tenant_id = :tenant AND r.code = c.vai_tro)
 ORDER BY 1;

INSERT INTO app_role_permissions (tenant_id, role_id, permission_id)
SELECT DISTINCT :tenant, r.id, p.id
  FROM _srs_cap c
  JOIN app_roles r   ON r.tenant_id = :tenant AND r.code = c.vai_tro
  JOIN permissions p ON p.code = c.ma
ON CONFLICT (tenant_id, role_id, permission_id) DO NOTHING;

-- Kiểm tra: số mã mỗi vai trò, tách mã SRS và mã cũ
SELECT r.code AS vai_tro, r.name,
       count(p.id) FILTER (WHERE p.code = ANY (ARRAY['PLATFORM_COMPANY_MANAGE', 'COMPANY_SUPPORT_GRANT', 'CUSTOMER_CREATE', 'CUSTOMER_EDIT', 'CUSTOMER_NAME_EDIT_APPROVE', 'CUSTOMER_SEARCH', 'CUSTOMER_VIEW_FULL', 'CUSTOMER_DEACTIVATE', 'CLUB_MANAGE', 'USER_ROLE_MANAGE', 'AUDIT_VIEW', 'SETTINGS_MANAGE', 'DATA_IMPORT', 'PRODUCT_MANAGE', 'PRICE_MANAGE', 'LEAD_CREATE', 'LEAD_ASSIGN', 'LEAD_WORK', 'APPOINTMENT_MANAGE', 'VISIT_RECORD', 'TRIAL_CREATE', 'ORDER_CREATE', 'ORDER_CONFIRM', 'ORDER_CANCEL_DRAFT', 'ORDER_CANCEL_CONFIRMED', 'PROMOTION_MANAGE', 'VOUCHER_MANAGE', 'VOUCHER_APPLY', 'CONTRACT_MANAGE', 'SALES_SPLIT_PROPOSE', 'SALES_SPLIT_APPROVE', 'PAYMENT_COLLECT', 'PAYMENT_CONFIRM_CASH', 'PAYMENT_CONFIRM', 'INSTALLMENT_CREATE', 'RECEIPT_PRINT', 'PAYMENT_VOID_REQUEST', 'PAYMENT_VOID_APPROVE', 'DEBT_ADJUST_REQUEST', 'DEBT_ADJUST_APPROVE', 'REFUND_REQUEST', 'REFUND_APPROVE', 'REFUND_APPROVE_EXEC', 'REFUND_PAY', 'SHIFT_OPEN_CLOSE', 'SHIFT_RECONCILE', 'CREDIT_APPLY', 'PACKAGE_CHANGE_REQUEST', 'PACKAGE_CHANGE_APPROVE', 'PACKAGE_CHANGE_APPLY', 'PACKAGE_CHANGE_SELF_APPROVE', 'PACKAGE_RESUME', 'PACKAGE_EXTEND_APPROVE', 'CHECKIN_PERFORM', 'CHECKIN_OVERRIDE', 'CHECKIN_BACKFILL', 'PT_ASSIGN', 'PT_SESSION_ADJUST_REQUEST', 'PT_SESSION_ADJUST_APPROVE', 'PT_PACKAGE_EXTEND', 'BOOKING_VIEW', 'BOOKING_CREATE', 'BOOKING_CONFIRM', 'BOOKING_RESCHEDULE', 'BOOKING_CANCEL', 'BOOKING_CANCEL_BY_PT', 'PT_SESSION_CONFIRM', 'PT_SESSION_OVERRIDE', 'PT_SCHEDULE_MANAGE', 'STAFF_MANAGE', 'STAFF_OFFBOARD', 'REPORT_FINANCE', 'REPORT_OPERATION', 'REPORT_SALES', 'REPORT_CONTROL'])) AS ma_srs,
       count(p.id) AS tong_ma
  FROM app_roles r
  LEFT JOIN app_role_permissions rp ON rp.role_id = r.id AND rp.tenant_id = :tenant
  LEFT JOIN permissions p ON p.id = rp.permission_id
 WHERE r.tenant_id = :tenant
 GROUP BY r.code, r.name
 ORDER BY r.code;

COMMIT;
