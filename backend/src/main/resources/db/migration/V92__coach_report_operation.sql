-- =============================================================================
-- V92 — PT xem báo cáo của PT (sổ lỗi dòng 42/43, 17/12/2026).
--
-- Báo cáo theo vai trò ở màn Tổng quan: mỗi vai trò xem phần của mình. PT (vai trò COACH) xem tab Vận hành
-- và bảng PT ở tab Doanh số của CLB mình. COACH trước đây không có mã REPORT_* nào nên không vào được
-- màn Tổng quan; cấp REPORT_OPERATION như Quản lý PT (PT_MANAGER) đang có. Bảng nào PT thấy ở tab Doanh số
-- do RoleReportService quyết định (chỉ bảng PT), không do mã quyền này. Chạy lại được.
-- =============================================================================
SET search_path = public, pg_catalog;

INSERT INTO public.app_role_permissions (tenant_id, role_id, permission_id)
SELECT r.tenant_id, r.id, p.id
  FROM public.app_roles r
  JOIN public.permissions p ON p.code = 'REPORT_OPERATION'
 WHERE r.code = 'COACH'
   AND NOT EXISTS (SELECT 1 FROM public.app_role_permissions x
                    WHERE x.tenant_id = r.tenant_id AND x.role_id = r.id AND x.permission_id = p.id);
