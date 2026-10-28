-- Kiểm Supabase sau V34–V35 (chỉ đọc). Biến psql: tenant.
\pset footer off
\echo '=== Migration gần nhất'
SELECT installed_rank, version, description, success, to_char(installed_on, 'DD/MM HH24:MI') AS luc
  FROM flyway_schema_history ORDER BY installed_rank DESC LIMIT 4;
\echo '=== Có đủ thứ backend đợt B + C cần'
SELECT 'V34 payment_void_requests' AS muc, to_regclass('public.payment_void_requests') IS NOT NULL AS co
UNION ALL SELECT 'V35 contracts.terminated_at', EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'contracts' AND column_name = 'terminated_at')
UNION ALL SELECT 'V35 receipts', to_regclass('public.receipts') IS NOT NULL
UNION ALL SELECT 'V35 refund_requests', to_regclass('public.refund_requests') IS NOT NULL
UNION ALL SELECT 'V35 discount_approval_requests', to_regclass('public.discount_approval_requests') IS NOT NULL
UNION ALL SELECT 'V35 view v_cong_no_don', to_regclass('public.v_cong_no_don') IS NOT NULL
UNION ALL SELECT 'V35 mã DISCOUNT_APPROVE_L1', EXISTS (SELECT 1 FROM permissions WHERE code = 'DISCOUNT_APPROVE_L1');
\echo '=== Hợp đồng theo trạng thái'
SELECT workflow_status AS trang_thai, count(*) AS so_hop_dong FROM contracts WHERE tenant_id = :tenant GROUP BY 1 ORDER BY 1;
\echo '=== Hợp đồng V35 đã dời sang "Chờ kích hoạt"'
SELECT count(*) AS so_hop_dong FROM audit_logs WHERE tenant_id = :tenant AND action = 'V35_CHO_KICH_HOAT';
\echo '=== CLB thiếu mã (mã CLB nằm trong số biên nhận BN-<mã>-000001)'
SELECT id, name FROM branches WHERE tenant_id = :tenant AND (code IS NULL OR btrim(code) = '');
\echo '=== Vai trò có quyền mới của đợt C'
SELECT r.code AS vai_tro, string_agg(p.code, ', ' ORDER BY p.code) AS ma_moi
  FROM app_roles r JOIN app_role_permissions rp ON rp.role_id = r.id JOIN permissions p ON p.id = rp.permission_id
 WHERE r.tenant_id = :tenant AND p.code IN ('DISCOUNT_MANUAL', 'DISCOUNT_APPROVE_L1', 'DISCOUNT_APPROVE_L2', 'CONTRACT_VIEW')
 GROUP BY r.code ORDER BY r.code;
