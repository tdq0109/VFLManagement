-- PostgreSQL: chạy sau khi tạo bảng public từ CRM_Phase_1.dbml.
-- Bổ sung một số ràng buộc và view; không thay thế các transaction/trigger
-- liên bảng trong thiet_ke_CRM_Phase_1.md. Chạy qua migration runner một lần.
-- Các view là báo cáo vận hành, không phải sổ cái hoặc hóa đơn điện tử.

BEGIN;

-- Quan hệ optional/shared có NULL nên unique thường chưa đủ.
CREATE UNIQUE INDEX uq_entitlement_shared
  ON membership_entitlements(membership_id, service_type_id, usage_kind)
  WHERE participant_id IS NULL;
CREATE UNIQUE INDEX uq_entitlement_person
  ON membership_entitlements(membership_id, participant_id, service_type_id, usage_kind)
  WHERE participant_id IS NOT NULL;

-- Không mở hai lượt cho cùng người, kể cả quét hai gói khác nhau.
CREATE UNIQUE INDEX uq_access_open_customer
  ON access_visits(branch_id, customer_id)
  WHERE checked_out_at IS NULL AND customer_id IS NOT NULL;
CREATE UNIQUE INDEX uq_access_open_bearer
  ON access_visits(branch_id, participant_id)
  WHERE checked_out_at IS NULL AND customer_id IS NULL;
CREATE UNIQUE INDEX uq_employee_open_attendance
  ON employee_attendance(employee_id)
  WHERE clock_out_at IS NULL AND approval_status <> 'rejected';

-- Một consume/chu kỳ booking; mở lại sau reversal phải tăng consumption_cycle.
CREATE UNIQUE INDEX uq_usage_booking_cycle
  ON usage_ledger(booking_id, booking_cycle)
  WHERE entry_type = 'consume' AND booking_id IS NOT NULL;
CREATE UNIQUE INDEX uq_usage_access
  ON usage_ledger(access_visit_id)
  WHERE entry_type = 'consume' AND access_visit_id IS NOT NULL;
CREATE UNIQUE INDEX uq_usage_initial_grant
  ON usage_ledger(entitlement_id)
  WHERE entry_type = 'grant';

ALTER TABLE bookings ADD CONSTRAINT ck_booking_positive_cycle
  CHECK (consumption_cycle > 0);
ALTER TABLE usage_ledger ADD CONSTRAINT ck_usage_booking_cycle
  CHECK (entry_type <> 'consume' OR booking_id IS NULL
         OR (booking_cycle IS NOT NULL AND booking_cycle > 0));
ALTER TABLE usage_ledger ADD CONSTRAINT ck_usage_consume_source
  CHECK (entry_type <> 'consume'
         OR ((booking_id IS NOT NULL)::integer + (access_visit_id IS NOT NULL)::integer = 1));
ALTER TABLE usage_ledger ADD CONSTRAINT ck_usage_not_self_reversal
  CHECK (reverses_entry_id IS NULL OR reverses_entry_id <> id);
ALTER TABLE staff_earnings ADD CONSTRAINT ck_earning_not_self_reversal
  CHECK (reverses_earning_id IS NULL OR reverses_earning_id <> id);
ALTER TABLE payroll_payments ADD CONSTRAINT ck_payroll_not_self_reversal
  CHECK (reverses_payment_id IS NULL OR reverses_payment_id <> id);
ALTER TABLE memberships ADD CONSTRAINT ck_membership_active_dates
  CHECK (status NOT IN ('active','frozen','expired','exhausted')
         OR (activated_at IS NOT NULL AND valid_from IS NOT NULL AND valid_until IS NOT NULL));
ALTER TABLE memberships ADD CONSTRAINT ck_membership_snapshot_limits
  CHECK ((max_freeze_count_snapshot IS NULL OR max_freeze_count_snapshot >= 0)
     AND (max_freeze_days_snapshot IS NULL OR max_freeze_days_snapshot >= 0)
     AND instance_no > 0);
ALTER TABLE payments ADD CONSTRAINT ck_payment_confirmed_metadata
  CHECK (status <> 'confirmed' OR (confirmed_at IS NOT NULL AND confirmed_by IS NOT NULL));
ALTER TABLE sessions ADD CONSTRAINT ck_series_occurrence_pair
  CHECK ((series_id IS NULL) = (series_occurrence_at IS NULL));

CREATE UNIQUE INDEX uq_target_club
  ON kpi_targets(branch_id, metric_code, basis, target_kind, period_start, period_end)
  WHERE scope = 'club';
CREATE UNIQUE INDEX uq_target_team
  ON kpi_targets(branch_id, team_role_id, metric_code, basis, target_kind, period_start, period_end)
  WHERE scope = 'team';
CREATE UNIQUE INDEX uq_target_employee
  ON kpi_targets(branch_id, employee_id, metric_code, basis, target_kind, period_start, period_end)
  WHERE scope = 'employee';

-- Không JOIN các bảng nhiều dòng trước khi SUM để tránh nhân tiền.
CREATE OR REPLACE VIEW v_order_balance AS
WITH sold AS (
  SELECT order_id, SUM(gross_amount) AS gross_sold FROM order_items GROUP BY order_id
), credited AS (
  SELECT c.order_id, SUM(i.gross_amount) AS gross_credited
  FROM credit_notes c JOIN credit_note_items i ON i.credit_note_id = c.id
  WHERE c.status = 'issued' GROUP BY c.order_id
), paid AS (
  SELECT order_id,
    SUM(CASE direction WHEN 'receipt' THEN amount ELSE -amount END) AS net_paid,
    SUM(pos_fee) AS processing_cost
  FROM payments WHERE status = 'confirmed' GROUP BY order_id
)
SELECT o.id AS order_id, o.order_no, o.branch_id, o.customer_id, o.currency, o.status,
  COALESCE(s.gross_sold,0) AS gross_sold,
  COALESCE(c.gross_credited,0) AS gross_credited,
  COALESCE(s.gross_sold,0)-COALESCE(c.gross_credited,0) AS adjusted_order_value,
  COALESCE(p.net_paid,0) AS net_paid,
  COALESCE(p.processing_cost,0) AS processing_cost,
  COALESCE(p.net_paid,0)-COALESCE(p.processing_cost,0) AS cash_after_fees,
  COALESCE(s.gross_sold,0)-COALESCE(c.gross_credited,0)-COALESCE(p.net_paid,0) AS balance_due
FROM orders o LEFT JOIN sold s ON s.order_id=o.id
LEFT JOIN credited c ON c.order_id=o.id LEFT JOIN paid p ON p.order_id=o.id;

-- Số dư âm là tiền dư/còn phải hoàn. Đơn draft/cancelled hiển thị riêng trên UI.
-- Nếu dùng lịch trả, thay đổi nghĩa vụ sau credit note phải cập nhật lịch có audit.
CREATE OR REPLACE VIEW v_installment_balance AS
WITH paid AS (
  SELECT a.installment_id,
    SUM(CASE p.direction WHEN 'receipt' THEN a.amount ELSE -a.amount END) AS net_paid
  FROM installment_allocations a JOIN payments p ON p.id=a.payment_id
  WHERE p.status='confirmed' GROUP BY a.installment_id
)
SELECT i.id AS installment_id, i.order_id, i.sequence_no, i.installment_type,
  i.due_at, i.amount_due, COALESCE(p.net_paid,0) AS net_paid,
  i.amount_due-COALESCE(p.net_paid,0) AS balance_due
FROM payment_installments i LEFT JOIN paid p ON p.installment_id=i.id;

-- Đây là số dư vận hành hiện tại, không tự khẳng định gói còn hạn/quyền CLB.
-- Pending hết TTL không tính reservation; transaction đặt lịch phải dọn/khóa phù hợp.
CREATE OR REPLACE VIEW v_entitlement_balance AS
WITH ledger AS (
  SELECT entitlement_id, SUM(delta_units) AS units_balance
  FROM usage_ledger GROUP BY entitlement_id
), reserved AS (
  SELECT entitlement_id, SUM(reserved_units) AS reserved_units
  FROM bookings WHERE status IN ('pending','confirmed','checked_in')
    AND (status <> 'pending' OR reservation_expires_at > now())
  GROUP BY entitlement_id
)
SELECT e.id AS entitlement_id, e.membership_id, e.participant_id,
  e.service_type_id, e.usage_kind, e.is_unlimited,
  CASE WHEN e.is_unlimited THEN NULL ELSE COALESCE(l.units_balance,0) END AS units_balance,
  COALESCE(r.reserved_units,0) AS reserved_units,
  CASE WHEN e.is_unlimited THEN NULL
       ELSE COALESCE(l.units_balance,0)-COALESCE(r.reserved_units,0) END AS available_units
FROM membership_entitlements e LEFT JOIN ledger l ON l.entitlement_id=e.id
LEFT JOIN reserved r ON r.entitlement_id=e.id;

CREATE OR REPLACE VIEW v_daily_collections AS
SELECT o.branch_id, (p.paid_at AT TIME ZONE b.timezone)::date AS business_date,
  o.currency, pr.revenue_category, p.method,
  SUM(CASE p.direction WHEN 'receipt' THEN a.gross_amount ELSE -a.gross_amount END) AS gross_collected,
  SUM(CASE p.direction WHEN 'receipt' THEN a.net_amount ELSE -a.net_amount END) AS collected_ex_vat,
  SUM(CASE p.direction WHEN 'receipt' THEN a.tax_amount ELSE -a.tax_amount END) AS tax_component,
  SUM(a.allocated_pos_fee) AS processing_cost,
  SUM(CASE p.direction WHEN 'receipt' THEN a.gross_amount ELSE -a.gross_amount END
      - a.allocated_pos_fee) AS cash_after_fees,
  SUM(ROUND((CASE p.direction WHEN 'receipt' THEN a.gross_amount ELSE -a.gross_amount END
      - a.allocated_pos_fee)/(1+i.tax_rate),2)) AS legacy_wb_basis
FROM payments p JOIN orders o ON o.id=p.order_id
JOIN branches b ON b.id=o.branch_id
JOIN payment_allocations a ON a.payment_id=p.id
JOIN order_items i ON i.id=a.order_item_id
JOIN product_versions pv ON pv.id=i.product_version_id
JOIN products pr ON pr.id=pv.product_id
WHERE p.status='confirmed'
GROUP BY o.branch_id, (p.paid_at AT TIME ZONE b.timezone)::date,
         o.currency, pr.revenue_category, p.method;

-- SALE/PT là hai nhóm ghi nhận riêng; không cộng hai nhóm thành tổng tiền CLB.
CREATE OR REPLACE VIEW v_employee_sales AS
SELECT o.branch_id, a.employee_id, a.credit_group, ev.basis,
  (ev.recognized_at AT TIME ZONE b.timezone)::date AS business_date,
  o.currency, pr.revenue_category, SUM(ev.credited_amount) AS credited_amount
FROM sales_credit_events ev JOIN sales_attributions a ON a.id=ev.attribution_id
JOIN order_items i ON i.id=a.order_item_id JOIN orders o ON o.id=i.order_id
JOIN branches b ON b.id=o.branch_id
JOIN product_versions pv ON pv.id=i.product_version_id
JOIN products pr ON pr.id=pv.product_id
JOIN payment_allocations pa ON pa.id=ev.payment_allocation_id
JOIN payments p ON p.id=pa.payment_id
WHERE p.status='confirmed'
GROUP BY o.branch_id, a.employee_id, a.credit_group, ev.basis,
  (ev.recognized_at AT TIME ZONE b.timezone)::date, o.currency, pr.revenue_category;

-- Show thực học khác lượt no-show bị trừ. Không JOIN giáo viên trước khi đếm sĩ số.
CREATE OR REPLACE VIEW v_class_occupancy AS
SELECT s.id AS session_id, s.branch_id, s.name, s.starts_at, s.ends_at,
  s.status, s.session_kind, s.capacity,
  COUNT(b.id) FILTER (WHERE b.status IN ('confirmed','checked_in','completed','no_show')
    OR (b.status='pending' AND b.reservation_expires_at > now())) AS occupied_seats,
  COUNT(b.id) FILTER (WHERE b.status='waitlisted') AS waitlist_count,
  COUNT(b.id) FILTER (WHERE b.checked_in_at IS NOT NULL AND b.status IN ('checked_in','completed')) AS attended_count,
  COUNT(b.id) FILTER (WHERE b.status='no_show') AS no_show_count
FROM sessions s LEFT JOIN bookings b ON b.session_id=s.id
GROUP BY s.id, s.branch_id, s.name, s.starts_at, s.ends_at, s.status, s.session_kind, s.capacity;

-- Có năm trong month_start để không trộn tháng của nhiều năm.
CREATE OR REPLACE VIEW v_pt_monthly_show AS
SELECT e.membership_id, bk.entitlement_id,
  date_trunc('month',s.starts_at AT TIME ZONE br.timezone)::date AS month_start,
  COUNT(*) AS completed_pt_bookings
FROM bookings bk JOIN sessions s ON s.id=bk.session_id
JOIN branches br ON br.id=s.branch_id
JOIN membership_entitlements e ON e.id=bk.entitlement_id
WHERE bk.status='completed' AND bk.checked_in_at IS NOT NULL
  AND bk.is_trial=false AND e.usage_kind='pt'
GROUP BY e.membership_id, bk.entitlement_id,
         date_trunc('month',s.starts_at AT TIME ZONE br.timezone)::date;

CREATE OR REPLACE VIEW v_payroll_balance AS
WITH earned AS (
  SELECT payroll_slip_id, SUM(amount_signed) AS net_pay
  FROM payroll_lines GROUP BY payroll_slip_id
), paid AS (
  SELECT payroll_slip_id, SUM(amount_signed) AS amount_paid
  FROM payroll_payments WHERE status='confirmed' GROUP BY payroll_slip_id
)
SELECT s.id AS payroll_slip_id, s.payroll_period_id, s.employee_id,
  s.status, s.currency, COALESCE(e.net_pay,0) AS net_pay,
  COALESCE(p.amount_paid,0) AS amount_paid,
  COALESCE(e.net_pay,0)-COALESCE(p.amount_paid,0) AS remaining_to_pay
FROM payroll_slips s LEFT JOIN earned e ON e.payroll_slip_id=s.id
LEFT JOIN paid p ON p.payroll_slip_id=s.id;

COMMIT;

-- Ví dụ lọc tháng: business_date >= DATE '2026-09-01'
--                    AND business_date < DATE '2026-10-01'.
-- Tính % mục tiêu: actual / NULLIF(target_value,0).
-- Bộ view trên chưa hiện thực cơ chế ghi dữ liệu, RBAC, cập nhật updated_at,
-- chống trùng lịch liên bảng, kiểm tra tổng tiền, chống âm lượt khi ghi đồng thời.
-- Các phần đó phải được triển khai theo mục 7 của tài liệu và kiểm thử tích hợp.
