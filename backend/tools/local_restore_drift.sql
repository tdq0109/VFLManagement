-- Sửa độ lệch đã biết giữa dump cũ và chuỗi migration, chạy bởi local_restore.ps1 sau pg_restore,
-- trước flyway migrate. Mỗi khối chỉ làm khi gặp đúng dạng lệch, nên chạy trên dump sạch là không-làm-gì.

-- promotions có từ trước V6: V6 dùng CREATE TABLE IF NOT EXISTS nên bỏ qua, bảng giữ tên ràng buộc
-- cũ ck_promotions_discount_kind / ck_promotions_discount_value. V48 DROP theo tên của V6
-- (ck_promotions_kind / ck_promotions_value) và V48 thay luôn nội dung, nên chỉ cần đổi tên.
DO $$
BEGIN
  IF EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_promotions_discount_kind'
             AND conrelid = 'public.promotions'::regclass)
     AND NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_promotions_kind'
             AND conrelid = 'public.promotions'::regclass) THEN
    ALTER TABLE public.promotions RENAME CONSTRAINT ck_promotions_discount_kind TO ck_promotions_kind;
  END IF;
  IF EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_promotions_discount_value'
             AND conrelid = 'public.promotions'::regclass)
     AND NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_promotions_value'
             AND conrelid = 'public.promotions'::regclass) THEN
    ALTER TABLE public.promotions RENAME CONSTRAINT ck_promotions_discount_value TO ck_promotions_value;
  END IF;
END $$;
