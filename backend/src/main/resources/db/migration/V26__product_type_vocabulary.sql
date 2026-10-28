-- Loại sản phẩm: một bộ từ vựng duy nhất của baseline V0.
--
--   product_type      membership | pt_package | class_pack | day_pass | pool_ticket | retail  (ck_products_1)
--   revenue_category  MBS | PT | RETAIL                                                        (ck_products_2)
--
-- Supabase (DB gốc) và module Sản phẩm của nhánh tdq0109 lưu thẻ hội viên là `membership_plan`
-- và revenue_category viết thường (`membership`, `pt`, `retail`, `day_pass`). Toàn bộ nghiệp vụ
-- hội viên — cấp gói, kích hoạt, bảo lưu, gia hạn, chuyển nhượng, kiểm sẵn sàng sản phẩm — so
-- với `membership`, nên trên Supabase mọi hợp đồng thẻ hội viên dừng ở "Sản phẩm loại
-- 'membership_plan' không cấp thành gói hội viên". Ngược lại, trên DB dựng từ repo, màn Sản phẩm
-- của tdq0109 ghi revenue_category = 'membership' và bị ck_products_2 từ chối.
--
-- File này đổi dữ liệu cũ, sửa CHECK của Supabase cho khớp và thêm CHECK của V0 khi chưa có.
-- Trên DB dựng từ repo chỉ phần sửa ck_products_phan_loai_dung_loai là có tác dụng (không có
-- CHECK đó thì bỏ qua).

-- 1. CHECK phân loại của Supabase đang ghim `membership_plan` — gỡ trước khi đổi dữ liệu.
ALTER TABLE public.products DROP CONSTRAINT IF EXISTS ck_products_phan_loai_dung_loai;

-- 2. Dữ liệu.
UPDATE public.products SET product_type = 'membership' WHERE product_type = 'membership_plan';
UPDATE public.products
   SET revenue_category = CASE
           WHEN product_type = 'membership' THEN 'MBS'
           WHEN product_type = 'pt_package' THEN 'PT'
           ELSE 'RETAIL'
       END
 WHERE revenue_category NOT IN ('MBS', 'PT', 'RETAIL');

-- 3. Ràng buộc: phân loại (loại hình tập chỉ cho thẻ hội viên, nhóm PT chỉ cho gói PT) theo từ
--    vựng mới, và bộ của V0 khi chưa có.
ALTER TABLE public.products ADD CONSTRAINT ck_products_phan_loai_dung_loai
    CHECK ((training_mode IS NULL OR product_type = 'membership')
           AND (pt_group IS NULL OR product_type = 'pt_package'));

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                    WHERE conrelid = 'public.products'::regclass AND conname = 'ck_products_1') THEN
        ALTER TABLE public.products ADD CONSTRAINT ck_products_1
            CHECK (product_type IN ('membership', 'pt_package', 'class_pack', 'day_pass', 'pool_ticket', 'retail'));
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                    WHERE conrelid = 'public.products'::regclass AND conname = 'ck_products_2') THEN
        ALTER TABLE public.products ADD CONSTRAINT ck_products_2
            CHECK (revenue_category IN ('MBS', 'PT', 'RETAIL'));
    END IF;
END $$;
