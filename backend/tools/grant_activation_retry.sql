-- Cấp quyền MEMBERSHIP_ACTIVATION_RETRY cho các vai trò được chọn.
--
--   psql "<chuỗi kết nối>" -v tenant=1 -f tools/grant_activation_retry.sql
--
-- ════════════════════════════════════════════════════════════════════
-- Vì sao quyền này không nằm trong migration
-- ════════════════════════════════════════════════════════════════════
--
-- `V11` chỉ ghi MÃ quyền vào danh mục. Việc ai được cầm mã đó là quyết định của chủ dự án, và
-- là dữ liệu — rút lại được bằng một câu DELETE, không cần sửa code và deploy.
-- `SchemaConformanceIT.migrationsGrantNothing` canh đúng ranh giới này.
--
-- ════════════════════════════════════════════════════════════════════
-- Vì sao không cấp cho mọi người bán
-- ════════════════════════════════════════════════════════════════════
--
-- Nút "Thử kích hoạt lại" KHÔNG bỏ qua điều kiện nào — nó chạy lại đúng bộ kiểm cũ. Nhưng nó
-- là việc làm SAU khi ai đó đã sửa nguyên nhân (khai `plan_benefits`, cấu hình P02, thu nốt
-- tiền), và nhóm sửa được những thứ ấy hẹp hơn nhóm bán hàng. Cấp rộng thì người bán sẽ bấm
-- lại nhiều lần cho một gói mà nguyên nhân chưa ai đụng tới — tốn công và làm nhiễu
-- `last_activation_attempt_at`, thứ dùng để biết đã ai xử lý chưa.
--
-- Mặc định dưới đây là DIRECTOR và LEADER. Sửa danh sách nếu chủ dự án chốt khác.

\set ON_ERROR_STOP on

BEGIN;

-- `app_roles` và `app_role_permissions` đều có tenant_id: cấp cho ĐÚNG tenant được truyền,
-- không phải cho mọi tenant có vai trò cùng mã. `permissions` thì dùng chung toàn hệ thống.
INSERT INTO app_role_permissions (tenant_id, role_id, permission_id)
SELECT r.tenant_id, r.id, p.id
  FROM app_roles r
  CROSS JOIN permissions p
 WHERE p.code = 'MEMBERSHIP_ACTIVATION_RETRY'
   AND r.tenant_id = :tenant
   AND r.code IN ('DIRECTOR', 'LEADER')
   AND NOT EXISTS (SELECT 1 FROM app_role_permissions x
                    WHERE x.tenant_id = r.tenant_id
                      AND x.role_id = r.id
                      AND x.permission_id = p.id);

COMMIT;

-- Kiểm: vai trò nào đang cầm mã này.
SELECT r.code AS vai_tro, p.code AS quyen
  FROM app_role_permissions rp
  JOIN app_roles   r ON r.id = rp.role_id AND r.tenant_id = rp.tenant_id
  JOIN permissions p ON p.id = rp.permission_id
 WHERE p.code = 'MEMBERSHIP_ACTIVATION_RETRY'
   AND rp.tenant_id = :tenant
 ORDER BY r.code;

-- Gói đang mắc, kèm lý do và lần thử gần nhất — danh sách việc cần làm của người có quyền này.
SELECT m.membership_no,
       m.status,
       m.activation_block_code,
       m.last_activation_attempt_at,
       left(coalesce(m.activation_block_detail, ''), 120) AS ly_do
  FROM memberships m
 WHERE m.tenant_id = :tenant
   AND m.activation_block_code IS NOT NULL
 ORDER BY m.last_activation_attempt_at DESC NULLS LAST, m.membership_no;
