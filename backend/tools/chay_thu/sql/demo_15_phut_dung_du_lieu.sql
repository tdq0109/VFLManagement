-- =============================================================================
-- Dọn dữ liệu test và dựng dữ liệu cho "Kịch bản demo 15 phút — CRM–ERP THE A" (24/10/2026).
--
-- CHỈ chạy trên DB cục bộ (crm_local) — bản chạy tập "Cách 1" của kịch bản. KHÔNG chạy lên Supabase.
--   docker exec -i crm-local-db psql -U crm_local -d crm_local -v ON_ERROR_STOP=1 < demo_15_phut_dung_du_lieu.sql
--
-- Trạng thái sau khi chạy = trạng thái kịch bản mô tả ở mục 2.1:
--   * 0 hợp đồng / đơn / phiếu thu / biên nhận / gói / ca / lượt vào cửa / lịch PT / thông báo.
--     Số chứng từ bắt đầu lại: HD-00001, BN-WESTBAY-000001 (Supabase có sẵn HD-00001/2 nên ở đó là HD-00003).
--   * dominmh 0123456788 (CUS0012): Lead "Đã giao" cho Đỗ Trưởng Nhóm, chưa liên hệ lần nào, chưa là hội viên.
--   * Lê Minh Cường 0987654321: hội viên "đang hoạt động", không có gói → check-in bị từ chối.
--   * Test 0869123456 (CUS-0013): Lead "Đã giao" cho Trần Sales từ 20/10, chưa liên hệ.
--   * Hội viên cũ khác giữ nguyên hồ sơ, không có gói; Trần Thị Bình Tạm khoá.
--   * Danh sách sản phẩm GIỮ NGUYÊN. Chỉ bổ sung "CLB được bán: West Bay" cho MBS12 (thiếu thì không lập
--     được hợp đồng khi bật productReadiness).
--   * P02 theo kịch bản: cần hợp đồng đã ký, nợ không chặn kích hoạt, ngày bắt đầu theo ngày yêu cầu.
--   * P6: giờ hoạt động West Bay 05:30–22:00 cả tuần; ca Vũ Huấn Luyện 06:00–21:00 từ 24/10 tới 31/10.
--
-- Bỏ qua trigger chống sửa (append-only) bằng session_replication_role = replica, nên khoá ngoại cũng
-- không được kiểm lúc xoá — cuối script dò mọi khoá ngoại, còn dòng mồ côi thì ROLLBACK cả lệnh.
-- =============================================================================
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL session_replication_role = replica;
SELECT set_config('crm.tenant_id', '1', true);

-- ─────────────── 1. Giao dịch: xoá hết ───────────────
DO $$
DECLARE t text;
BEGIN
    FOREACH t IN ARRAY ARRAY[
        'access_attempts',
        'access_visits',
        'booking_events',
        'bookings',
        'session_staff',
        'sessions',
        'staff_earnings',
        'cash_day_closings',
        'cash_sessions',
        'club_visits',
        'consultation_appointments',
        'trial_outcomes',
        'trial_pass_uses',
        'trial_passes',
        'contract_addenda',
        'contract_discounts',
        'contract_documents',
        'contracts',
        'credit_note_items',
        'credit_notes',
        'customer_change_requests',
        'discount_approval_requests',
        'operation_requests',
        'installment_allocations',
        'installment_credit_allocations',
        'payment_installments',
        'lead_tasks',
        'lead_activities',
        'membership_branch_access',
        'membership_change_requests',
        'membership_changes',
        'membership_entitlements',
        'membership_freezes',
        'membership_participants',
        'membership_staff_assignments',
        'memberships',
        'members_status_quarantine',
        'renewal_milestones',
        'usage_ledger',
        'notifications',
        'order_item_participants',
        'order_items',
        'orders',
        'payment_allocations',
        'payment_void_requests',
        'payments',
        'receipts',
        'receipt_counters',
        'refund_requests',
        'sales_attributions',
        'sales_credit_events',
        'voucher_redemptions',
        'employee_shifts'
    ] LOOP
        EXECUTE format('DELETE FROM public.%I', t);
    END LOOP;
END $$;

-- ─────────────── 2. Khách test và Lead không thuộc kịch bản ───────────────
CREATE TEMP TABLE khach_test ON COMMIT DROP AS
SELECT id FROM customers
 WHERE tenant_id = 1 AND customer_code IN ('KH-123826', 'CUS-7397', 'CUS-7398', 'CUS-7399', 'CUS-7400');

-- Lead đã Thành công (gắn đơn vừa xoá), Lead tái tục (gắn gói vừa xoá), Lead của khách test.
CREATE TEMP TABLE lead_bo ON COMMIT DROP AS
SELECT id FROM leads
 WHERE tenant_id = 1
   AND id <> (SELECT l.id FROM leads l JOIN customers c ON c.id = l.customer_id
               WHERE c.customer_code = 'CUS0012' AND l.opportunity_type = 'new_sale' ORDER BY l.id LIMIT 1)
   AND (stage = 'won' OR opportunity_type = 'renewal' OR customer_id IN (SELECT id FROM khach_test));

DELETE FROM lead_stage_history WHERE lead_id IN (SELECT id FROM lead_bo);
DELETE FROM lead_owner_history WHERE lead_id IN (SELECT id FROM lead_bo);
-- Hội thoại chatbot gắn Lead bị xoá (lead_id bắt buộc): xoá cùng tin nhắn.
DELETE FROM messages WHERE conversation_id IN (SELECT id FROM conversations WHERE lead_id IN (SELECT id FROM lead_bo));
DELETE FROM conversation_assignments WHERE conversation_id IN (SELECT id FROM conversations WHERE lead_id IN (SELECT id FROM lead_bo));
DELETE FROM chatbot_sessions WHERE conversation_id IN (SELECT id FROM conversations WHERE lead_id IN (SELECT id FROM lead_bo));
DELETE FROM conversations WHERE lead_id IN (SELECT id FROM lead_bo);
DELETE FROM leads WHERE id IN (SELECT id FROM lead_bo);

DELETE FROM members WHERE customer_id IN (SELECT id FROM khach_test);
DELETE FROM customer_care_assignments WHERE customer_branch_id IN
    (SELECT id FROM customer_branches WHERE customer_id IN (SELECT id FROM khach_test));
DELETE FROM customer_branches WHERE customer_id IN (SELECT id FROM khach_test);
DELETE FROM customer_consents WHERE customer_id IN (SELECT id FROM khach_test);
DELETE FROM messages WHERE conversation_id IN (SELECT id FROM conversations WHERE customer_id IN (SELECT id FROM khach_test));
DELETE FROM conversation_assignments WHERE conversation_id IN (SELECT id FROM conversations WHERE customer_id IN (SELECT id FROM khach_test));
DELETE FROM chatbot_sessions WHERE conversation_id IN (SELECT id FROM conversations WHERE customer_id IN (SELECT id FROM khach_test));
DELETE FROM conversations WHERE customer_id IN (SELECT id FROM khach_test);
UPDATE vouchers SET customer_id = NULL WHERE customer_id IN (SELECT id FROM khach_test);
DELETE FROM customers WHERE id IN (SELECT id FROM khach_test);

-- Lead bán thêm cũ (17/09) của các hội viên cũ không có trong kịch bản. Còn mở thì Cảnh báo SLA (A1)
-- hiện thêm dòng ngoài dominmh / Test — kể cả Lead chưa gắn CLB, vì bộ lọc CLB vẫn hiện Lead chưa có
-- CLB. Đóng với lý do; khách Test được tạo ở bước 4 nên không bị đụng.
UPDATE leads SET stage = 'lost', closed_at = now(), lost_reason = 'Dọn dữ liệu trước demo 24/10', updated_at = now()
 WHERE tenant_id = 1 AND stage NOT IN ('won', 'lost')
   AND customer_id NOT IN (SELECT id FROM customers WHERE customer_code IN ('CUS0012', 'CUS-0013'));

-- ─────────────── 3. dominmh: Lead "Đã giao", chưa liên hệ, chưa là hội viên ───────────────
DELETE FROM members WHERE customer_id = (SELECT id FROM customers WHERE customer_code = 'CUS0012');
UPDATE leads l
   SET stage = 'assigned', assigned_sale_id = (SELECT id FROM employees WHERE full_name = 'Đỗ Trưởng Nhóm'),
       closed_at = NULL, won_at = NULL, won_order_id = NULL, won_payment_id = NULL, lost_reason = NULL,
       next_follow_up_at = NULL, updated_at = l.created_at
 WHERE l.customer_id = (SELECT id FROM customers WHERE customer_code = 'CUS0012') AND l.opportunity_type = 'new_sale';
DELETE FROM lead_stage_history h
 USING leads l JOIN customers c ON c.id = l.customer_id
 WHERE h.lead_id = l.id AND c.customer_code = 'CUS0012' AND h.from_stage IS NOT NULL;
INSERT INTO lead_stage_history (tenant_id, lead_id, from_stage, to_stage, changed_by, changed_at, reason,
                                idempotency_key, is_migration_snapshot)
SELECT 1, l.id, 'new', 'assigned', (SELECT id FROM users WHERE login = 'gd'), l.created_at + interval '1 second',
       'Giao cho Đỗ Trưởng Nhóm', 'demo2410-giao-' || l.id, false
  FROM leads l JOIN customers c ON c.id = l.customer_id
 WHERE c.customer_code = 'CUS0012' AND l.opportunity_type = 'new_sale';

-- ─────────────── 4. Khách "Test" 0869123456 + Lead giao Trần Sales từ 20/10 ───────────────
INSERT INTO customers (tenant_id, customer_code, full_name, phone, source_id, created_at, updated_at)
SELECT 1, 'CUS-0013', 'Test', '0869123456', (SELECT id FROM lead_sources WHERE tenant_id = 1 AND code = 'PAGE'),
       timestamptz '2026-10-20 09:00+07', timestamptz '2026-10-20 09:00+07'
 WHERE NOT EXISTS (SELECT 1 FROM customers WHERE tenant_id = 1 AND phone = '0869123456');
INSERT INTO customer_branches (tenant_id, customer_id, branch_id, status, created_at)
SELECT 1, c.id, b.id, 'active', c.created_at FROM customers c, branches b
 WHERE c.tenant_id = 1 AND c.phone = '0869123456' AND b.tenant_id = 1 AND b.code = 'WESTBAY'
   AND NOT EXISTS (SELECT 1 FROM customer_branches x WHERE x.customer_id = c.id AND x.branch_id = b.id);
INSERT INTO leads (tenant_id, customer_id, branch_id, assigned_sale_id, stage, opportunity_type, source_id,
                   created_at, updated_at)
SELECT 1, c.id, b.id, (SELECT id FROM employees WHERE full_name = 'Trần Sales'), 'assigned', 'new_sale', c.source_id,
       c.created_at, c.created_at
  FROM customers c, branches b
 WHERE c.tenant_id = 1 AND c.phone = '0869123456' AND b.tenant_id = 1 AND b.code = 'WESTBAY'
   AND NOT EXISTS (SELECT 1 FROM leads l WHERE l.customer_id = c.id AND l.stage NOT IN ('won', 'lost'));
INSERT INTO lead_stage_history (tenant_id, lead_id, from_stage, to_stage, changed_by, changed_at, reason,
                                idempotency_key, is_migration_snapshot)
SELECT 1, l.id, v.tu, v.den, (SELECT id FROM users WHERE login = 'gd'), l.created_at + v.lech, v.ly_do,
       'demo2410-' || v.den || '-' || l.id, false
  FROM leads l JOIN customers c ON c.id = l.customer_id,
       (VALUES (NULL::varchar, 'new'::varchar, interval '0', 'Lead từ fanpage'),
               ('new', 'assigned', interval '1 second', 'Giao cho Trần Sales')) AS v (tu, den, lech, ly_do)
 WHERE c.phone = '0869123456' AND l.stage = 'assigned';
INSERT INTO lead_owner_history (tenant_id, lead_id, employee_id, valid_from, assigned_by, reason,
                                is_migration_snapshot, created_at)
SELECT 1, l.id, l.assigned_sale_id, l.created_at + interval '1 second', (SELECT id FROM users WHERE login = 'gd'),
       'Giao cho Trần Sales', false, l.created_at + interval '1 second'
  FROM leads l JOIN customers c ON c.id = l.customer_id
 WHERE c.phone = '0869123456' AND l.stage = 'assigned';

-- ─────────────── 5. Sản phẩm: chỉ bổ sung CLB được bán cho MBS12 ───────────────
INSERT INTO plan_branch_access (tenant_id, product_version_id, branch_id)
SELECT 1, v.id, b.id FROM product_versions v JOIN products p ON p.id = v.product_id, branches b
 WHERE p.tenant_id = 1 AND p.code = 'MBS12' AND b.code = 'WESTBAY'
   AND NOT EXISTS (SELECT 1 FROM plan_branch_access a WHERE a.product_version_id = v.id AND a.branch_id = b.id);

-- ─────────────── 6. P02 theo kịch bản ───────────────
UPDATE tenants
   SET settings = jsonb_set(coalesce(settings, '{}'::jsonb), '{membership,activation}',
                            '{"configured": true, "contractRequired": true, "debtBlocksActivation": false,
                              "startDateRule": "REQUESTED_DATE"}'::jsonb, true)
 WHERE id = 1;

-- ─────────────── 7. P6: giờ hoạt động West Bay + ca HLV ───────────────
DELETE FROM branch_operating_hours WHERE branch_id = (SELECT id FROM branches WHERE code = 'WESTBAY');
INSERT INTO branch_operating_hours (tenant_id, branch_id, day_of_week, is_closed, opens_at, closes_at, closes_next_day)
SELECT 1, b.id, d, false, time '05:30', time '22:00', false
  FROM branches b, generate_series(1, 7) AS d WHERE b.code = 'WESTBAY';
INSERT INTO employee_shifts (tenant_id, branch_id, employee_id, starts_at, ends_at, status, assigned_by)
SELECT 1, b.id, e.id, (ngay + time '06:00') AT TIME ZONE 'Asia/Ho_Chi_Minh',
       (ngay + time '21:00') AT TIME ZONE 'Asia/Ho_Chi_Minh', 'scheduled', (SELECT id FROM users WHERE login = 'leader')
  FROM branches b, employees e, generate_series(date '2026-10-24', date '2026-10-31', interval '1 day') AS ngay
 WHERE b.code = 'WESTBAY' AND e.full_name = 'Vũ Huấn Luyện';

-- ─────────────── 8. Dò khoá ngoại: còn dòng mồ côi thì huỷ cả lệnh ───────────────
DO $$
DECLARE r record; n bigint; loi int := 0; dk text;
BEGIN
    FOR r IN
        SELECT c.conrelid::regclass AS con, c.confrelid::regclass AS cha, c.conname,
               array_agg(a1.attname ORDER BY k.ord) AS cot_con, array_agg(a2.attname ORDER BY k.ord) AS cot_cha
          FROM pg_constraint c
          CROSS JOIN LATERAL unnest(c.conkey, c.confkey) WITH ORDINALITY AS k (con_att, cha_att, ord)
          JOIN pg_attribute a1 ON a1.attrelid = c.conrelid AND a1.attnum = k.con_att
          JOIN pg_attribute a2 ON a2.attrelid = c.confrelid AND a2.attnum = k.cha_att
         WHERE c.contype = 'f' AND c.connamespace = 'public'::regnamespace
         GROUP BY c.oid, c.conrelid, c.confrelid, c.conname
    LOOP
        SELECT string_agg(format('x.%I = p.%I', r.cot_con[i], r.cot_cha[i]), ' AND ')
          INTO dk FROM generate_subscripts(r.cot_con, 1) AS i;
        EXECUTE format('SELECT count(*) FROM %s x WHERE %s AND NOT EXISTS (SELECT 1 FROM %s p WHERE %s)',
                       r.con,
                       (SELECT string_agg(format('x.%I IS NOT NULL', col), ' AND ') FROM unnest(r.cot_con) col),
                       r.cha, dk) INTO n;
        IF n > 0 THEN
            loi := loi + 1;
            RAISE NOTICE 'Mồ côi: % dòng ở %.% → % (%)', n, r.con, r.cot_con, r.cha, r.conname;
        END IF;
    END LOOP;
    IF loi > 0 THEN RAISE EXCEPTION 'Còn % khoá ngoại có dòng mồ côi — huỷ toàn bộ', loi; END IF;
END $$;

COMMIT;
