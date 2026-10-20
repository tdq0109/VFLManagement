-- Việc 3 — GHI: gắn CLB hoặc đóng các lead chưa gắn CLB, theo file kế hoạch /work/ke_hoach.csv
-- (cột lead_id,viec,clb; viec = gan | dong). Biến psql: tenant, nguoi_lam (login), ly_do.
-- Một giao dịch: kiểm đủ điều kiện trước, sai một dòng là ROLLBACK cả lô.
\set ON_ERROR_STOP on
BEGIN;

CREATE TEMP TABLE _kh (lead_id bigint, viec text, clb text) ON COMMIT DROP;
\copy _kh FROM '/work/ke_hoach.csv' WITH (FORMAT csv, HEADER true)

CREATE TEMP TABLE _ts ON COMMIT DROP AS
SELECT :tenant::bigint AS tenant_id,
       (SELECT u.id FROM users u WHERE u.tenant_id = :tenant AND u.login = :'nguoi_lam') AS user_id,
       (SELECT u.employee_id FROM users u WHERE u.tenant_id = :tenant AND u.login = :'nguoi_lam') AS employee_id,
       :'ly_do'::text AS ly_do;

DO $$
DECLARE t record; n int;
BEGIN
  SELECT * INTO t FROM _ts;
  IF t.user_id IS NULL THEN RAISE EXCEPTION 'Không thấy tài khoản người làm trong tenant %.', t.tenant_id; END IF;
  IF EXISTS (SELECT 1 FROM _kh WHERE viec NOT IN ('gan', 'dong')) THEN RAISE EXCEPTION 'Cột viec chỉ nhận gan / dong.'; END IF;
  SELECT count(*) INTO n FROM _kh k LEFT JOIN leads l ON l.id = k.lead_id AND l.tenant_id = t.tenant_id
   WHERE l.id IS NULL OR l.branch_id IS NOT NULL;
  IF n > 0 THEN RAISE EXCEPTION '% lead không tồn tại hoặc đã có CLB — dữ liệu đã đổi sau lúc xem; chạy lại để xem mới.', n; END IF;
  SELECT count(*) INTO n FROM _kh k WHERE k.viec = 'gan'
     AND NOT EXISTS (SELECT 1 FROM branches b WHERE b.tenant_id = t.tenant_id AND b.code = k.clb);
  IF n > 0 THEN RAISE EXCEPTION '% dòng gắn vào mã CLB không có.', n; END IF;
  SELECT count(*) INTO n FROM _kh k JOIN leads l ON l.id = k.lead_id WHERE k.viec = 'dong' AND l.stage IN ('won', 'lost');
  IF n > 0 THEN RAISE EXCEPTION '% lead định đóng đã ở Thành công / Không thành công.', n; END IF;
END $$;

-- Gắn CLB
WITH g AS (
  SELECT l.id, l.customer_id, b.id AS branch_id, b.code
    FROM _kh k JOIN leads l ON l.id = k.lead_id
    JOIN _ts t ON t.tenant_id = l.tenant_id
    JOIN branches b ON b.tenant_id = l.tenant_id AND b.code = k.clb
   WHERE k.viec = 'gan'
), cap_nhat AS (
  UPDATE leads l SET branch_id = g.branch_id, updated_at = now()
    FROM g WHERE l.id = g.id
  RETURNING l.id, l.tenant_id, g.branch_id, g.customer_id, g.code
), khach_clb AS (
  INSERT INTO customer_branches (tenant_id, customer_id, branch_id, status)
  SELECT DISTINCT c.tenant_id, c.customer_id, c.branch_id, 'active' FROM cap_nhat c
  ON CONFLICT (tenant_id, customer_id, branch_id) DO NOTHING
  RETURNING id
)
INSERT INTO audit_logs (tenant_id, actor_user_id, branch_id, action, entity_type, entity_id, before_data, after_data, reason, occurred_at)
SELECT c.tenant_id, t.user_id, c.branch_id, 'LEAD_GAN_CLB', 'LEAD', c.id,
       jsonb_build_object('branch_id', NULL), jsonb_build_object('branch_id', c.branch_id, 'clb', c.code),
       t.ly_do, now()
  FROM cap_nhat c CROSS JOIN _ts t;

-- Đóng Không thành công
WITH d AS (
  SELECT l.id, l.tenant_id, l.stage AS tu
    FROM _kh k JOIN leads l ON l.id = k.lead_id
   WHERE k.viec = 'dong'
), ls AS (
  INSERT INTO lead_stage_history (tenant_id, lead_id, from_stage, to_stage, changed_by, changed_at, reason, idempotency_key)
  SELECT d.tenant_id, d.id, d.tu, 'lost', t.user_id, now(), t.ly_do, 'don-lead-khong-clb:' || d.id
    FROM d CROSS JOIN _ts t
  ON CONFLICT (tenant_id, idempotency_key) DO NOTHING
  RETURNING lead_id
), dong AS (
  UPDATE leads l SET stage = 'lost', closed_at = now(), lost_reason = t.ly_do, next_follow_up_at = NULL, updated_at = now()
    FROM d CROSS JOIN _ts t
   WHERE l.id = d.id
  RETURNING l.id, l.tenant_id, d.tu
)
INSERT INTO audit_logs (tenant_id, actor_user_id, branch_id, action, entity_type, entity_id, before_data, after_data, reason, occurred_at)
SELECT x.tenant_id, t.user_id, NULL, 'LEAD_DONG', 'LEAD', x.id,
       jsonb_build_object('stage', x.tu), jsonb_build_object('stage', 'lost'), t.ly_do, now()
  FROM dong x CROSS JOIN _ts t;

-- Kết quả
\echo '=== Sau khi ghi'
SELECT l.id AS lead_id, l.stage AS giai_doan, coalesce(b.code, '-') AS clb, k.viec
  FROM _kh k JOIN leads l ON l.id = k.lead_id LEFT JOIN branches b ON b.id = l.branch_id
 ORDER BY l.id;
SELECT count(*) AS con_lead_mo_chua_gan_clb FROM leads
 WHERE tenant_id = :tenant AND branch_id IS NULL AND stage NOT IN ('won', 'lost');

COMMIT;
