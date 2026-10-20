-- Việc 3 — XEM các lead chưa gắn CLB (chỉ đọc). Biến psql: tenant.
\pset footer off
\echo '=== CLB'
SELECT b.code AS ma_clb, b.name AS ten_clb, b.id
  FROM branches b
 WHERE b.tenant_id = :tenant AND b.is_active
 ORDER BY b.id;

\echo '=== Lead chưa gắn CLB'
SELECT l.id AS lead_id,
       l.stage AS giai_doan,
       c.full_name AS khach,
       CASE WHEN c.phone IS NULL THEN '(chưa có số)'
            ELSE left(c.phone, 3) || '****' || right(c.phone, 3) END AS sdt,
       coalesce(s.name, '-') AS nguon,
       coalesce(e.full_name, '-') AS sale,
       to_char(l.created_at AT TIME ZONE 'Asia/Ho_Chi_Minh', 'DD/MM/YYYY') AS ngay_tao,
       (SELECT count(*) FROM lead_activities a WHERE a.lead_id = l.id) AS so_lan_cham_soc,
       (SELECT string_agg(DISTINCT b2.code, ',') FROM customer_branches cb JOIN branches b2 ON b2.id = cb.branch_id
         WHERE cb.customer_id = l.customer_id AND cb.tenant_id = l.tenant_id) AS clb_cua_khach
  FROM leads l
  JOIN customers c ON c.id = l.customer_id
  LEFT JOIN lead_sources s ON s.id = l.source_id
  LEFT JOIN employees e ON e.id = l.assigned_sale_id
 WHERE l.tenant_id = :tenant AND l.branch_id IS NULL
 ORDER BY l.id;
