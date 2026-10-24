-- =============================================================================
-- V44 — Bù mặc định cột và cột thiếu so với baseline V0 trên DB dựng từ Supabase (24/10/2026)
--
-- FAIL-01 (vòng test UI 24/10): V42 chỉ đặt mặc định cho created_at / updated_at; JOB-04 tái tục vẫn
-- lỗi trên DB nâng cấp vì lead_stage_history.changed_at, lead_stage_history.is_migration_snapshot và
-- lead_owner_history.is_migration_snapshot NOT NULL mà không có mặc định.
--
-- So từng cột của DB local (sao từ Supabase) với DB dựng từ V0 thì lệch 83 cột: cùng NOT NULL,
-- V0 có DEFAULT, Supabase không (bảng do Hibernate dựng). Câu INSERT viết tay hoặc hàm trong DB bỏ
-- qua cột nào trong số đó đều hỏng. Migration này đặt đúng mặc định của V0 cho cả 83 cột.
--
-- Thêm cột lead_stage_history.membership_request_id (V0 có, Supabase không): hàm
-- crm_record_free_activation_win (áp dụng kích hoạt miễn phí) ghi vào cột này.
--
-- Chỉ đặt mặc định khi cột tồn tại và CHƯA có mặc định — không đổi dữ liệu, không đổi kiểu, không
-- đè mặc định đang có. DB dựng từ V0 không đổi gì. Chạy lại được.
-- =============================================================================
SET search_path = public, pg_catalog;

DO $$
DECLARE r record;
BEGIN
    FOR r IN
        SELECT v.tbl, v.col, v.dflt
          FROM (VALUES
        ('access_attempts', 'attempted_at', 'now()'),
        ('attendance_breaks', 'is_paid', 'false'),
        ('audit_logs', 'occurred_at', 'now()'),
        ('branches', 'is_active', 'true'),
        ('branches', 'timezone', '''Asia/Ho_Chi_Minh''::character varying'),
        ('class_series', 'is_active', 'true'),
        ('class_series', 'timezone', '''Asia/Ho_Chi_Minh''::character varying'),
        ('club_visits', 'outcome', '''club_tour''::character varying'),
        ('compensation_terms', 'commission_rate', '0'),
        ('compensation_terms', 'currency', '''VND''::character varying'),
        ('compensation_terms', 'default_session_fee', '0'),
        ('compensation_terms', 'overtime_multiplier', '1'),
        ('consultation_appointments', 'status', '''scheduled''::character varying'),
        ('contracts', 'status', '''draft''::character varying'),
        ('credit_notes', 'status', '''draft''::character varying'),
        ('customer_branches', 'status', '''active''::character varying'),
        ('employee_attendance', 'approval_status', '''pending''::character varying'),
        ('employee_busy_blocks', 'is_private', 'true'),
        ('employee_busy_blocks', 'status', '''active''::character varying'),
        ('employee_shifts', 'expected_break_minutes', '0'),
        ('employee_shifts', 'status', '''scheduled''::character varying'),
        ('employees', 'employment_status', '''active''::character varying'),
        ('kpi_targets', 'target_kind', '''target''::character varying'),
        ('lead_activities', 'status', '''open''::character varying'),
        ('lead_owner_history', 'is_migration_snapshot', 'false'),
        ('lead_sources', 'is_active', 'true'),
        ('lead_stage_history', 'changed_at', 'now()'),
        ('lead_stage_history', 'is_migration_snapshot', 'false'),
        ('leads', 'opportunity_type', '''new_sale''::character varying'),
        ('leads', 'stage', '''new''::character varying'),
        ('leave_requests', 'is_paid', 'false'),
        ('leave_requests', 'status', '''requested''::character varying'),
        ('members', 'status', '''active''::character varying'),
        ('membership_change_requests', 'proposal', '''{}''::jsonb'),
        ('membership_change_requests', 'requested_at', 'now()'),
        ('membership_change_requests', 'status', '''requested''::character varying'),
        ('membership_changes', 'bonus_days', '0'),
        ('membership_changes', 'bonus_months', '0'),
        ('membership_entitlements', 'is_unlimited', 'false'),
        ('membership_entitlements', 'units_per_use', '1'),
        ('membership_freezes', 'status', '''requested''::character varying'),
        ('membership_participants', 'is_bearer', 'false'),
        ('memberships', 'instance_no', '1'),
        ('memberships', 'status', '''pending''::character varying'),
        ('order_items', 'bonus_days', '0'),
        ('order_items', 'bonus_months', '0'),
        ('order_items', 'bonus_sessions', '0'),
        ('order_items', 'discount_amount', '0'),
        ('order_items', 'discount_rate', '0'),
        ('order_items', 'is_gift', 'false'),
        ('order_items', 'quantity', '1'),
        ('orders', 'currency', '''VND''::character varying'),
        ('orders', 'status', '''draft''::character varying'),
        ('payment_allocations', 'allocated_pos_fee', '0'),
        ('payments', 'direction', '''receipt''::character varying'),
        ('payments', 'pos_fee', '0'),
        ('payments', 'status', '''pending''::character varying'),
        ('payroll_lines', 'quantity', '1'),
        ('payroll_payments', 'status', '''pending''::character varying'),
        ('payroll_periods', 'status', '''draft''::character varying'),
        ('payroll_slips', 'currency', '''VND''::character varying'),
        ('payroll_slips', 'status', '''draft''::character varying'),
        ('plan_benefits', 'allocation_scope', '''shared''::character varying'),
        ('plan_benefits', 'units_per_use', '1'),
        ('product_versions', 'activation_payment_ratio', '1'),
        ('product_versions', 'cancel_cutoff_minutes', '0'),
        ('product_versions', 'deduct_late_cancel', 'false'),
        ('product_versions', 'deduct_no_show', 'false'),
        ('product_versions', 'duration_days', '0'),
        ('product_versions', 'duration_months', '0'),
        ('product_versions', 'max_participants', '1'),
        ('products', 'is_active', 'true'),
        ('service_types', 'is_active', 'true'),
        ('shift_templates', 'end_day_offset', '0'),
        ('shift_templates', 'expected_break_minutes', '0'),
        ('spaces', 'exclusive_booking', 'true'),
        ('spaces', 'is_active', 'true'),
        ('staff_earnings', 'status', '''pending''::character varying'),
        ('tenants', 'currency', '''VND''::character varying'),
        ('tenants', 'settings', '''{}''::jsonb'),
        ('tenants', 'status', '''active''::character varying'),
        ('tenants', 'timezone', '''Asia/Ho_Chi_Minh''::character varying'),
        ('users', 'is_active', 'true')
          ) AS v (tbl, col, dflt)
          JOIN information_schema.columns c
            ON c.table_schema = 'public' AND c.table_name = v.tbl AND c.column_name = v.col
         WHERE c.column_default IS NULL
    LOOP
        EXECUTE format('ALTER TABLE public.%I ALTER COLUMN %I SET DEFAULT %s', r.tbl, r.col, r.dflt);
    END LOOP;
END $$;

ALTER TABLE public.lead_stage_history ADD COLUMN IF NOT EXISTS membership_request_id bigint;

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint c
                    WHERE c.conrelid = 'public.lead_stage_history'::regclass AND c.contype = 'f'
                      AND pg_get_constraintdef(c.oid) ILIKE '%membership_request_id%') THEN
        ALTER TABLE public.lead_stage_history ADD CONSTRAINT fk_lead_stage_history_membership_request
            FOREIGN KEY (tenant_id, membership_request_id)
            REFERENCES public.membership_change_requests (tenant_id, id) NOT VALID;
    END IF;
END $$;
