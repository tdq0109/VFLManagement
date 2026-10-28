-- Kiểm Supabase sau V29–V33 (chỉ đọc). Biến psql: tenant.
\pset footer off
\echo '=== 5 migration gần nhất'
SELECT installed_rank, version, description, success, to_char(installed_on, 'DD/MM HH24:MI') AS luc
  FROM flyway_schema_history ORDER BY installed_rank DESC LIMIT 6;
\echo '=== Có đủ thứ backend nhánh mới cần'
SELECT 'V29 pt_booking_policies' AS muc, to_regclass('public.pt_booking_policies') IS NOT NULL AS co
UNION ALL SELECT 'V30 mã TRIAL_CREATE', EXISTS (SELECT 1 FROM permissions WHERE code = 'TRIAL_CREATE')
UNION ALL SELECT 'V31 leads.expected_value', EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'leads' AND column_name = 'expected_value')
UNION ALL SELECT 'V32 customer_consents', to_regclass('public.customer_consents') IS NOT NULL
UNION ALL SELECT 'V32 customer_change_requests', to_regclass('public.customer_change_requests') IS NOT NULL
UNION ALL SELECT 'V33 lead_type có upsell', EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_v2_lead_type' AND pg_get_constraintdef(oid) LIKE '%upsell%');
\echo '=== Lead theo 9 giai đoạn'
SELECT stage AS giai_doan, count(*) AS so_lead FROM leads WHERE tenant_id = :tenant GROUP BY stage ORDER BY 1;
\echo '=== Vai trò và số mã quyền'
SELECT r.code AS vai_tro, count(rp.permission_id) AS so_ma
  FROM app_roles r LEFT JOIN app_role_permissions rp ON rp.role_id = r.id
 WHERE r.tenant_id = :tenant GROUP BY r.code ORDER BY r.code;
