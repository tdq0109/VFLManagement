-- =============================================================================
-- V58 — Gỡ lead "Mới" tự sinh cho người dùng gói nhiều người (03/11/2026)
--
-- Thêm "Người mới (chưa có hồ sơ)" vào gói Family / 2 người tạo hồ sơ khách, và trigger customers_auto_lead
-- (V23) tự sinh thêm một lead "Mới", chưa gắn CLB, cho người đó. Họ là người sử dụng gói, không phải khách
-- tiềm năng — lead này làm bẩn màn Lead ("Vinh CUS-0003" trên bản test). Từ PR này HopDongCommandService tắt
-- trigger cho lần tạo đó; migration này dọn các lead đã lỡ sinh.
--
-- Chỉ xoá lead thoả TẤT CẢ:
--   - còn ở bước 'new', chưa gắn CLB, mọi dòng lịch sử bước là dòng tự động ('auto-lead-…');
--   - không có hoạt động chăm sóc nào, không có đơn nào gắn lead hoặc do chính khách đó mua;
--   - khách là người sử dụng gói trong đơn của NGƯỜI KHÁC (order_item_participants).
-- Lead nào còn bị bảng khác trỏ tới (lịch hẹn, vé, …) thì giữ nguyên. Hồ sơ khách giữ nguyên. Ghi audit_logs.
-- Chạy lại được.
-- =============================================================================
SET search_path = public, pg_catalog;

DO $$
DECLARE
  r record;
  so_xoa integer := 0;
BEGIN
  FOR r IN
    SELECT l.id, l.tenant_id, l.customer_id
      FROM public.leads l
     WHERE l.stage = 'new'
       AND l.branch_id IS NULL
       AND NOT EXISTS (SELECT 1 FROM public.lead_stage_history h
                        WHERE h.lead_id = l.id AND coalesce(h.idempotency_key, '') NOT LIKE 'auto-lead-%')
       AND NOT EXISTS (SELECT 1 FROM public.lead_activities a WHERE a.lead_id = l.id)
       AND NOT EXISTS (SELECT 1 FROM public.orders o
                        WHERE o.tenant_id = l.tenant_id AND (o.lead_id = l.id OR o.customer_id = l.customer_id))
       AND EXISTS (SELECT 1 FROM public.order_item_participants p
                     JOIN public.order_items i ON i.tenant_id = p.tenant_id AND i.id = p.order_item_id
                     JOIN public.orders o ON o.tenant_id = i.tenant_id AND o.id = i.order_id
                    WHERE p.tenant_id = l.tenant_id AND p.customer_id = l.customer_id
                      AND o.customer_id IS DISTINCT FROM l.customer_id)
  LOOP
    BEGIN
      DELETE FROM public.lead_stage_history WHERE lead_id = r.id;
      DELETE FROM public.leads WHERE id = r.id;
      INSERT INTO public.audit_logs (tenant_id, entity_type, entity_id, action, before_data, reason)
      VALUES (r.tenant_id, 'Lead', r.id, 'DELETE',
              jsonb_build_object('customerId', r.customer_id, 'stage', 'new'),
              'V58: lead tự sinh cho người sử dụng gói nhiều người (không phải khách tiềm năng)');
      so_xoa := so_xoa + 1;
    EXCEPTION WHEN foreign_key_violation THEN
      RAISE NOTICE 'V58: giữ lead % (còn bảng khác trỏ tới)', r.id;
    END;
  END LOOP;
  RAISE NOTICE 'V58: đã gỡ % lead', so_xoa;
END $$;
