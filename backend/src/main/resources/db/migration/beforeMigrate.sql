-- Callback Flyway: chạy trước MỖI lượt migrate, không ghi vào flyway_schema_history.
--
-- Supabase (DB gốc, không dựng từ V0) có permissions.created_at / updated_at NOT NULL mà
-- KHÔNG có DEFAULT. V11, V14, V15 thêm quyền mà không ghi hai cột đó (dựa vào DEFAULT của
-- baseline V0), nên trên Supabase chúng dừng ở "null value in column created_at". Sửa ba
-- file đó sẽ đổi checksum trên mọi DB đã chạy chúng; đặt DEFAULT ở đây thì không.
--
-- Chỉ đặt DEFAULT — idempotent, vô hại trên DB đã có sẵn DEFAULT.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = 'permissions' AND column_name = 'created_at') THEN
        ALTER TABLE public.permissions ALTER COLUMN created_at SET DEFAULT now();
        ALTER TABLE public.permissions ALTER COLUMN updated_at SET DEFAULT now();
    END IF;
END $$;
