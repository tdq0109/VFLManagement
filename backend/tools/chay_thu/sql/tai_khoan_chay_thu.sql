-- Việc 2 — Tài khoản chạy thử đủ vai trò SRS tại MỘT CLB (Supabase, sau khi đã chạy V29–V33).
-- Biến psql: tenant, clb (mã CLB), tien_to (đầu login, mặc định ct). Mật khẩu đọc từ biến môi
-- trường CT_MAT_KHAU (không nằm trong file, không hiện trên dòng lệnh).
-- Chạy lại được: đã có thì giữ, chỉ đặt lại mật khẩu và bổ sung vai trò còn thiếu.
\set ON_ERROR_STOP on
\getenv mat_khau CT_MAT_KHAU
\if :{?mat_khau}
\else
  DO $$ BEGIN RAISE EXCEPTION 'Thiếu mật khẩu (biến môi trường CT_MAT_KHAU).'; END $$;
\endif
SELECT CASE WHEN to_regprocedure('extensions.crypt(text,text)') IS NOT NULL THEN 'extensions' ELSE 'public' END AS sch \gset

BEGIN;

CREATE TEMP TABLE _ts ON COMMIT DROP AS
SELECT :tenant::bigint AS tenant_id,
       (SELECT b.id FROM branches b WHERE b.tenant_id = :tenant AND b.code = :'clb') AS branch_id;

-- Danh sách tài khoản: login, họ tên, vai trò phân quyền, vị trí công việc (job_roles)
CREATE TEMP TABLE _tk (hau_to text, ho_ten text, vai_tro text, vi_tri text, vi_tri_ten text) ON COMMIT DROP;
INSERT INTO _tk VALUES
  ('quanly',  'Chạy thử — Quản lý CLB', 'MANAGER',    'QUAN_LY_CLB', 'Quản lý CLB'),
  ('sale',    'Chạy thử — Sale',        'SALE',       'SALE',        'Sale'),
  ('letan',   'Chạy thử — Lễ tân',      'RECEPTION',  'LE_TAN',      'Lễ tân'),
  ('thungan', 'Chạy thử — Thu ngân',    'CASHIER',    'THU_NGAN',    'Thu ngân'),
  ('ketoan',  'Chạy thử — Kế toán',     'ACCOUNTANT', 'KE_TOAN',     'Kế toán'),
  ('pt',      'Chạy thử — PT',          'COACH',      'PT',          'Huấn luyện viên PT'),
  ('qlpt',    'Chạy thử — Quản lý PT',  'PT_MANAGER', 'QUAN_LY_PT',  'Quản lý PT');

DO $$
DECLARE t record; thieu text;
BEGIN
  SELECT * INTO t FROM _ts;
  IF t.branch_id IS NULL THEN RAISE EXCEPTION 'Không thấy CLB có mã này trong tenant %.', t.tenant_id; END IF;
  SELECT string_agg(k.vai_tro, ', ') INTO thieu FROM _tk k
   WHERE NOT EXISTS (SELECT 1 FROM app_roles r WHERE r.tenant_id = t.tenant_id AND r.code = k.vai_tro);
  IF thieu IS NOT NULL THEN
    RAISE EXCEPTION 'Tenant chưa có vai trò: % — chạy 4_V29_V33_SUPABASE.cmd (V30 + cấp quyền SRS) trước.', thieu;
  END IF;
END $$;

-- 1. Vị trí công việc
INSERT INTO job_roles (tenant_id, code, name)
SELECT DISTINCT t.tenant_id, k.vi_tri, k.vi_tri_ten FROM _tk k CROSS JOIN _ts t
 WHERE NOT EXISTS (SELECT 1 FROM job_roles j WHERE j.tenant_id = t.tenant_id AND j.code = k.vi_tri);

-- 2. Nhân viên (mã CT-<HẬU TỐ>)
INSERT INTO employees (tenant_id, employee_code, home_branch_id, full_name, hire_date, employment_status)
SELECT t.tenant_id, upper(:'tien_to') || '-' || upper(k.hau_to), t.branch_id, k.ho_ten,
       (now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date, 'active'
  FROM _tk k CROSS JOIN _ts t
 WHERE NOT EXISTS (SELECT 1 FROM employees e WHERE e.tenant_id = t.tenant_id
                     AND e.employee_code = upper(:'tien_to') || '-' || upper(k.hau_to));

-- 3. Tài khoản (login <tien_to>_<hau_to>); chạy lại = đặt lại mật khẩu, bật lại tài khoản
INSERT INTO users (tenant_id, employee_id, login, password_hash, is_active)
SELECT t.tenant_id, e.id, lower(:'tien_to') || '_' || k.hau_to,
       :sch.crypt(:'mat_khau', :sch.gen_salt('bf', 10)), true
  FROM _tk k CROSS JOIN _ts t
  JOIN employees e ON e.tenant_id = t.tenant_id AND e.employee_code = upper(:'tien_to') || '-' || upper(k.hau_to)
 WHERE NOT EXISTS (SELECT 1 FROM users u WHERE u.tenant_id = t.tenant_id AND u.login = lower(:'tien_to') || '_' || k.hau_to);
UPDATE users u SET password_hash = :sch.crypt(:'mat_khau', :sch.gen_salt('bf', 10)), is_active = true, updated_at = now()
  FROM _tk k CROSS JOIN _ts t
 WHERE u.tenant_id = t.tenant_id AND u.login = lower(:'tien_to') || '_' || k.hau_to;

-- 4. Vai trò phân quyền tại CLB chạy thử (user_branch_roles — chỉ CLB đó)
INSERT INTO user_branch_roles (tenant_id, user_id, branch_id, role_id)
SELECT t.tenant_id, u.id, t.branch_id, r.id
  FROM _tk k CROSS JOIN _ts t
  JOIN users u ON u.tenant_id = t.tenant_id AND u.login = lower(:'tien_to') || '_' || k.hau_to
  JOIN app_roles r ON r.tenant_id = t.tenant_id AND r.code = k.vai_tro
ON CONFLICT (tenant_id, user_id, branch_id, role_id) DO NOTHING;

-- 5. Vị trí công việc tại CLB
INSERT INTO employee_job_roles (tenant_id, employee_id, branch_id, job_role_id, valid_from)
SELECT t.tenant_id, e.id, t.branch_id, j.id, e.hire_date
  FROM _tk k CROSS JOIN _ts t
  JOIN employees e ON e.tenant_id = t.tenant_id AND e.employee_code = upper(:'tien_to') || '-' || upper(k.hau_to)
  JOIN job_roles j ON j.tenant_id = t.tenant_id AND j.code = k.vi_tri
 WHERE NOT EXISTS (SELECT 1 FROM employee_job_roles x WHERE x.tenant_id = t.tenant_id
                     AND x.employee_id = e.id AND x.branch_id = t.branch_id AND x.job_role_id = j.id);

COMMIT;

\echo '=== Tài khoản chạy thử'
SELECT u.login, e.full_name AS ho_ten, string_agg(DISTINCT r.code, ', ') AS vai_tro, b.code AS clb,
       count(DISTINCT p.id) AS so_quyen, u.is_active AS dang_mo
  FROM users u
  JOIN employees e ON e.id = u.employee_id
  JOIN user_branch_roles ubr ON ubr.user_id = u.id
  JOIN branches b ON b.id = ubr.branch_id
  JOIN app_roles r ON r.id = ubr.role_id
  LEFT JOIN app_role_permissions rp ON rp.role_id = r.id
  LEFT JOIN permissions p ON p.id = rp.permission_id
 WHERE u.tenant_id = :tenant AND u.login LIKE lower(:'tien_to') || '\_%'
 GROUP BY u.login, e.full_name, b.code, u.is_active
 ORDER BY u.login;
