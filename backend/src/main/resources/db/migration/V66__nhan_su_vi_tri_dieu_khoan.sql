-- =============================================================================
-- V66 — Nhân sự: vị trí, điều khoản lương, tham số, mã quyền (SRS Nhân sự v1.1, 28/11/2026)
--
-- Kế hoạch 4 tuần: S-02 (nền tảng) và phần dữ liệu của S-03 (quyền theo mã).
--   1. employee_job_roles: hạng PT/GV, quản lý trực tiếp, vị trí chính (BR-NS-02).
--   2. compensation_terms: loại hợp đồng, mức đóng BH, công chuẩn, đơn giá dạy, người duyệt (UC-NS-04).
--      pay_basis giữ CHECK cũ: monthly = Lương cứng, daily = Lương theo công; hourly không cho chọn ở màn.
--      Tiền numeric(18,2) như các cột tiền đang có (BR-NS-25).
--   3. hr_parameters: tham số nhân sự có phiên bản, theo CLB (chỉ tạo bảng; đọc / ghi ở S-06).
--   4. Mã quyền nhân sự (UC-NS-25) và cấp cho vai trò ĐANG CÓ để giữ nguyên quyền hôm nay:
--        HR_VIEW / HR_MANAGE  ← vai trò đang qua NhanVienService.READ / WRITE
--                               (ADMIN, DIRECTOR, MANAGER, LEADER + vai trò giữ EMPLOYEE_VIEW,
--                                EMPLOYEE_MANAGE, STAFF_MANAGE, HR_MANAGE)
--        HR_PII_VIEW, PAYROLL_VIEW ← Quản lý CLB trở lên (MANAGER, DIRECTOR, ADMIN = CEO)
--        HR_SETTINGS, PAYROLL_APPROVE / CLOSE / PAY, EARNING_ADJUST, COMMISSION_POLICY_*
--                             ← Giám đốc, CEO (DIRECTOR, ADMIN)
--        PAYROLL_ISSUE        ← CEO (ADMIN): hôm nay chỉ CEO phát hành phiếu lương
--        ATTENDANCE_MANAGE    ← Quản lý tổ trở lên (LEADER, PT_MANAGER, MANAGER, DIRECTOR, ADMIN)
--      Sau đó chỉnh ở màn Vai trò & quyền.
-- Chạy lại được.
-- =============================================================================
SET search_path = public, pg_catalog;

-- 1. Vị trí của nhân viên ---------------------------------------------------------
ALTER TABLE public.employee_job_roles
    ADD COLUMN IF NOT EXISTS rank varchar(20),
    ADD COLUMN IF NOT EXISTS manager_employee_id bigint REFERENCES public.employees (id),
    ADD COLUMN IF NOT EXISTS is_primary boolean NOT NULL DEFAULT false;

DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_employee_job_roles_rank') THEN
    ALTER TABLE public.employee_job_roles ADD CONSTRAINT ck_employee_job_roles_rank
        CHECK (rank IS NULL OR rank IN ('junior', 'senior', 'master'));
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_employee_job_roles_manager_self') THEN
    ALTER TABLE public.employee_job_roles ADD CONSTRAINT ck_employee_job_roles_manager_self
        CHECK (manager_employee_id IS NULL OR manager_employee_id <> employee_id);
  END IF;
END $$;

-- Vị trí chính: mỗi người tối đa một vị trí chính còn hiệu lực. Đặt sẵn cho dữ liệu cũ: vị trí còn hiệu lực
-- ở CLB chính, không có thì vị trí còn hiệu lực mở sớm nhất.
UPDATE public.employee_job_roles j SET is_primary = true
 WHERE j.id IN (
     SELECT DISTINCT ON (r.employee_id) r.id
       FROM public.employee_job_roles r JOIN public.employees e ON e.id = r.employee_id
      WHERE r.valid_to IS NULL OR r.valid_to >= current_date
      ORDER BY r.employee_id, (r.branch_id = e.home_branch_id) DESC, r.valid_from, r.id)
   AND NOT EXISTS (SELECT 1 FROM public.employee_job_roles x
                    WHERE x.employee_id = j.employee_id AND x.is_primary);
CREATE UNIQUE INDEX IF NOT EXISTS uq_employee_job_roles_primary
    ON public.employee_job_roles (tenant_id, employee_id) WHERE is_primary AND valid_to IS NULL;
CREATE INDEX IF NOT EXISTS ix_employee_job_roles_manager
    ON public.employee_job_roles (tenant_id, manager_employee_id) WHERE manager_employee_id IS NOT NULL;

-- 2. Điều khoản lương --------------------------------------------------------------
ALTER TABLE public.compensation_terms
    ADD COLUMN IF NOT EXISTS employment_type varchar(20) NOT NULL DEFAULT 'official',
    ADD COLUMN IF NOT EXISTS insurance_base numeric(18,2),
    ADD COLUMN IF NOT EXISTS standard_days numeric(4,1),
    ADD COLUMN IF NOT EXISTS pt_rate_mode varchar(10),
    ADD COLUMN IF NOT EXISTS pt_session_rate numeric(18,2),
    ADD COLUMN IF NOT EXISTS pt_session_percent numeric(5,4),
    ADD COLUMN IF NOT EXISTS class_rate numeric(18,2),
    ADD COLUMN IF NOT EXISTS approved_by bigint REFERENCES public.users (id);

DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_compensation_terms_hr') THEN
    ALTER TABLE public.compensation_terms ADD CONSTRAINT ck_compensation_terms_hr CHECK (
        employment_type IN ('official', 'probation', 'part_time', 'collaborator')
        AND (insurance_base IS NULL OR insurance_base >= 0)
        AND (standard_days IS NULL OR standard_days > 0)
        AND (pt_rate_mode IS NULL OR pt_rate_mode IN ('fixed', 'percent'))
        AND (pt_session_rate IS NULL OR pt_session_rate >= 0)
        AND (pt_session_percent IS NULL OR pt_session_percent BETWEEN 0 AND 1)
        AND (class_rate IS NULL OR class_rate >= 0));
  END IF;
END $$;
COMMENT ON COLUMN public.compensation_terms.pay_basis IS
    'monthly = Lương cứng (base_amount = lương tháng); daily = Lương theo công (base_amount = đơn giá một công). '
    'hourly giữ cho dữ liệu cũ, không cho chọn (SRS Nhân sự v1.1, BR-NS-04).';

-- 3. Tham số nhân sự --------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.hr_parameters (
    id           bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    tenant_id    bigint      NOT NULL REFERENCES public.tenants (id),
    branch_id    bigint      REFERENCES public.branches (id),
    param_key    varchar(60) NOT NULL,
    param_value  jsonb       NOT NULL,
    valid_from   date        NOT NULL,
    created_by   bigint      NOT NULL REFERENCES public.users (id),
    created_at   timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uq_hr_parameters UNIQUE NULLS NOT DISTINCT (tenant_id, branch_id, param_key, valid_from)
);
COMMENT ON TABLE public.hr_parameters IS
    'Tham số nhân sự có phiên bản (V66): branch_id NULL = toàn công ty; giá trị áp = dòng valid_from lớn nhất ≤ ngày. Chỉ thêm.';

DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_policies WHERE schemaname = 'public' AND tablename = 'hr_parameters'
                 AND policyname = 'tenant_isolation') THEN
    ALTER TABLE public.hr_parameters ENABLE ROW LEVEL SECURITY;
    ALTER TABLE public.hr_parameters FORCE ROW LEVEL SECURITY;
    CREATE POLICY tenant_isolation ON public.hr_parameters
        USING (tenant_id = public.crm_current_tenant_id() AND EXISTS (SELECT 1 FROM public.tenants z
               WHERE z.id = tenant_id AND z.status::text = 'active'))
        WITH CHECK (tenant_id = public.crm_current_tenant_id() AND EXISTS (SELECT 1 FROM public.tenants z
               WHERE z.id = tenant_id AND z.status::text = 'active'));
    CREATE TRIGGER tenant_identity_immutable BEFORE UPDATE ON public.hr_parameters
        FOR EACH ROW EXECUTE FUNCTION public.crm_guard_identity();
  END IF;
  IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'crm_app') THEN
    GRANT SELECT, INSERT ON public.hr_parameters TO crm_app;
    EXECUTE format('GRANT USAGE, SELECT ON SEQUENCE %s TO crm_app',
                   pg_get_serial_sequence('public.hr_parameters', 'id'));
  END IF;
END $$;

-- 4. Mã quyền nhân sự và cấp cho vai trò đang có -------------------------------------
INSERT INTO public.permissions (code, description, created_at, updated_at) VALUES
  ('HR_VIEW', 'Nhân sự: xem danh sách và hồ sơ nhân viên trong phạm vi CLB.', now(), now()),
  ('HR_MANAGE', 'Nhân sự: thêm, sửa hồ sơ, vị trí, điều khoản lương, nghỉ việc.', now(), now()),
  ('HR_SETTINGS', 'Nhân sự: sửa tham số nhân sự (luật nghỉ, BH, khung chấm công, ngưỡng duyệt).', now(), now()),
  ('HR_PII_VIEW', 'Nhân sự: xem bản rõ CCCD / số tài khoản (có ghi nhật ký).', now(), now()),
  ('ATTENDANCE_MANAGE', 'Chấm công: bảng công, bổ sung / duyệt công, giám sát ca.', now(), now()),
  ('EARNING_ADJUST', 'Lương: lập điều chỉnh thu nhập, sửa giá trị buổi PT.', now(), now()),
  ('COMMISSION_POLICY_MANAGE', 'Lương: soạn chính sách hoa hồng theo mốc.', now(), now()),
  ('COMMISSION_POLICY_APPROVE', 'Lương: duyệt chính sách hoa hồng theo mốc.', now(), now()),
  ('PAYROLL_VIEW', 'Lương: xem bảng lương, thu nhập của nhân viên trong phạm vi.', now(), now()),
  ('PAYROLL_CLOSE', 'Lương: chốt kỳ lương.', now(), now()),
  ('PAYROLL_APPROVE', 'Lương: duyệt kỳ lương, duyệt điều chỉnh vượt ngưỡng, soạn phiếu lương.', now(), now()),
  ('PAYROLL_ISSUE', 'Lương: phát hành phiếu lương.', now(), now()),
  ('PAYROLL_PAY', 'Lương: ghi nhận chi trả phiếu lương.', now(), now())
ON CONFLICT (code) DO NOTHING;

-- Cấp theo mã vai trò (app_roles.code) của từng tenant; vai trò nào đã có quyền thì bỏ qua.
INSERT INTO public.app_role_permissions (tenant_id, role_id, permission_id)
SELECT r.tenant_id, r.id, p.id
  FROM public.app_roles r
  JOIN (VALUES
        ('HR_VIEW', ARRAY['ADMIN', 'DIRECTOR', 'MANAGER', 'LEADER']),
        ('HR_MANAGE', ARRAY['ADMIN', 'DIRECTOR', 'MANAGER', 'LEADER']),
        ('HR_PII_VIEW', ARRAY['ADMIN', 'DIRECTOR', 'MANAGER']),
        ('PAYROLL_VIEW', ARRAY['ADMIN', 'DIRECTOR', 'MANAGER']),
        ('HR_SETTINGS', ARRAY['ADMIN', 'DIRECTOR']),
        ('PAYROLL_APPROVE', ARRAY['ADMIN', 'DIRECTOR']),
        ('PAYROLL_CLOSE', ARRAY['ADMIN', 'DIRECTOR']),
        ('PAYROLL_PAY', ARRAY['ADMIN', 'DIRECTOR']),
        ('EARNING_ADJUST', ARRAY['ADMIN', 'DIRECTOR']),
        ('COMMISSION_POLICY_MANAGE', ARRAY['ADMIN', 'DIRECTOR']),
        ('COMMISSION_POLICY_APPROVE', ARRAY['ADMIN', 'DIRECTOR']),
        ('PAYROLL_ISSUE', ARRAY['ADMIN']),
        ('ATTENDANCE_MANAGE', ARRAY['ADMIN', 'DIRECTOR', 'MANAGER', 'PT_MANAGER', 'LEADER'])
       ) AS g (ma, vai_tro) ON r.code = ANY (g.vai_tro)
  JOIN public.permissions p ON p.code = g.ma
 WHERE NOT EXISTS (SELECT 1 FROM public.app_role_permissions x
                    WHERE x.tenant_id = r.tenant_id AND x.role_id = r.id AND x.permission_id = p.id);

-- Vai trò khác đang xem / sửa hồ sơ nhờ mã cũ (READ / WRITE nhận các mã này) giữ nguyên quyền đó.
INSERT INTO public.app_role_permissions (tenant_id, role_id, permission_id)
SELECT DISTINCT rp.tenant_id, rp.role_id, p.id
  FROM public.app_role_permissions rp
  JOIN public.permissions cu ON cu.id = rp.permission_id
  JOIN (VALUES ('EMPLOYEE_VIEW', 'HR_VIEW'),
               ('EMPLOYEE_MANAGE', 'HR_VIEW'), ('EMPLOYEE_MANAGE', 'HR_MANAGE'),
               ('STAFF_MANAGE', 'HR_VIEW'), ('STAFF_MANAGE', 'HR_MANAGE'),
               ('HR_MANAGE', 'HR_VIEW')) AS m (cu, moi) ON m.cu = cu.code
  JOIN public.permissions p ON p.code = m.moi
 WHERE NOT EXISTS (SELECT 1 FROM public.app_role_permissions x
                    WHERE x.tenant_id = rp.tenant_id AND x.role_id = rp.role_id AND x.permission_id = p.id);
