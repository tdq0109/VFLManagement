-- =============================================================================
-- V43 — Sửa usage_kind của quyền lợi gói (23/10/2026)
--
-- Màn Sản phẩm (SanPhamCommandService.ganQuyenLoi) từng ghi usage_kind = 'unlimited' / 'sessions'
-- vào plan_benefits — trộn LOẠI dùng với CÁCH tính. Schema chuẩn (V0) chỉ nhận access | class | pt
-- (ck_plan_benefits / ck_membership_entitlements), nhưng DB dựng từ Supabase không có CHECK đó nên
-- dữ liệu sai lọt vào và được chép sang membership_entitlements khi cấp gói. Hậu quả: check-in (đọc
-- 'access') báo khách không có quyền dùng được; Lịch PT (đọc 'pt') không thấy gói PT.
--
-- Sửa theo dịch vụ của quyền lợi — GYM → access, CLASS → class, PT → pt; dịch vụ khác: 'sessions' của
-- gói PT → pt, còn lại → access. "Không giới hạn" vẫn suy từ total_units / is_unlimited, không đổi.
-- Sau đó dựng lại CHECK nếu thiếu (NOT VALID để không chặn migration vì một dòng lạ; dòng mới bị kiểm).
-- Chạy lại được.
-- =============================================================================
SET search_path = public, pg_catalog;

UPDATE public.plan_benefits pb
   SET usage_kind = CASE
           WHEN st.code = 'CLASS' THEN 'class'
           WHEN st.code = 'PT' THEN 'pt'
           WHEN st.code = 'GYM' THEN 'access'
           WHEN pb.usage_kind = 'sessions' AND p.product_type = 'pt_package' THEN 'pt'
           ELSE 'access' END
  FROM public.service_types st, public.product_versions v, public.products p
 WHERE st.id = pb.service_type_id
   AND v.id = pb.product_version_id AND p.id = v.product_id
   AND pb.usage_kind NOT IN ('access', 'class', 'pt');

UPDATE public.membership_entitlements e
   SET usage_kind = CASE
           WHEN st.code = 'CLASS' THEN 'class'
           WHEN st.code = 'PT' THEN 'pt'
           WHEN st.code = 'GYM' THEN 'access'
           ELSE 'access' END
  FROM public.service_types st
 WHERE st.id = e.service_type_id
   AND e.usage_kind NOT IN ('access', 'class', 'pt');

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint c
                    WHERE c.conrelid = 'public.plan_benefits'::regclass AND c.contype = 'c'
                      AND pg_get_constraintdef(c.oid) ILIKE '%usage_kind%') THEN
        ALTER TABLE public.plan_benefits ADD CONSTRAINT ck_plan_benefits_usage_kind
            CHECK (usage_kind IN ('access', 'class', 'pt')) NOT VALID;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint c
                    WHERE c.conrelid = 'public.membership_entitlements'::regclass AND c.contype = 'c'
                      AND pg_get_constraintdef(c.oid) ILIKE '%usage_kind%') THEN
        ALTER TABLE public.membership_entitlements ADD CONSTRAINT ck_membership_entitlements_usage_kind
            CHECK (usage_kind IN ('access', 'class', 'pt')) NOT VALID;
    END IF;
END $$;
