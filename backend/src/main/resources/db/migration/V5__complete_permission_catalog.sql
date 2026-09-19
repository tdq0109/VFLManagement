-- V5: the rest of the permission catalog.
--
-- The application checks 24 permission codes; before this migration the table held 8. Every
-- other code was checked against a row that did not exist, so no role could ever hold it and
-- the check could only ever refuse. That is safe but useless: it made those actions
-- unreachable rather than restricted.
--
-- ════════════════════════════════════════════════════════════════════
-- Catalog only — this migration grants NOTHING
-- ════════════════════════════════════════════════════════════════════
--
-- `permissions` is global vocabulary: a code existing here says the system knows the word, not
-- that anybody may do it. Reach comes from app_role_permissions (per tenant) plus where the
-- role is assigned (tenant_user_roles = tenant scope, user_branch_roles = those branches).
--
-- A migration that also granted would be a schema change quietly making a policy decision for
-- every tenant at once. SchemaConformanceIT asserts this file contains no grant.
--
-- ════════════════════════════════════════════════════════════════════
-- P06 note — read before assuming these are settled
-- ════════════════════════════════════════════════════════════════════
--
-- Five of these belong to policy P06, which is still open:
--
--   MEMBERSHIP_CHANGE_APPROVE, MEMBERSHIP_CHANGE_APPLY,
--   MEMBERSHIP_USAGE_ADJUST, MEMBER_CONTACT_READ, MEMBER_FINANCE_READ
--
-- Adding the words does not decide who gets them. Until P06 is settled, granting these to a
-- role is a deliberate act by the project owner, recorded in a data script — not something a
-- migration or a developer does on the way past.

INSERT INTO permissions (code, description, created_at, updated_at) VALUES
  -- Access control
  ('ACCESS_CHECKIN',             'Thực hiện check-in / check-out tại CLB', now(), now()),
  ('ACCESS_MANAGE',              'Quản lý token ra vào và lịch sử truy cập', now(), now()),

  -- Membership (P06 — chưa chốt ai được cấp)
  ('MEMBERSHIP_CHANGE_APPROVE',  'Duyệt yêu cầu thay đổi gói hội viên (P06)', now(), now()),
  ('MEMBERSHIP_CHANGE_APPLY',    'Áp dụng yêu cầu thay đổi gói đã duyệt (P06)', now(), now()),
  ('MEMBERSHIP_USAGE_ADJUST',    'Điều chỉnh số lượt sử dụng của gói (P06)', now(), now()),
  ('MEMBERSHIP_USAGE_READ',      'Xem lịch sử sử dụng gói', now(), now()),
  ('MEMBER_CONTACT_READ',        'Xem thông tin liên hệ chưa che của hội viên (P06)', now(), now()),
  ('MEMBER_FINANCE_READ',        'Xem thông tin tài chính của hội viên (P06)', now(), now()),

  -- Sales and finance
  ('SALES_WRITE',                'Tạo và xác nhận đơn hàng', now(), now()),
  ('ORDER_CREATE',               'Tạo đơn hàng', now(), now()),
  ('FINANCE_WRITE',              'Ghi nhận thanh toán, hoàn tiền', now(), now()),

  -- CRM
  ('CRM_READ',                   'Xem lead và hoạt động chăm sóc', now(), now()),
  ('CRM_WRITE',                  'Tạo và cập nhật lead, hoạt động chăm sóc', now(), now()),

  -- Administration
  ('BRANCH_MANAGE',              'Quản lý CLB và khu vực tập', now(), now()),
  ('CATALOG_MANAGE',             'Quản lý sản phẩm và phiên bản giá', now(), now()),
  ('HR_MANAGE',                  'Quản lý nhân viên, ca làm, bảng lương', now(), now())
ON CONFLICT (code) DO NOTHING;
