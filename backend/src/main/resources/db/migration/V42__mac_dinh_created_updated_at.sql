-- =============================================================================
-- V42 — Mặc định now() cho created_at / updated_at (23/10/2026)
--
-- Lỗi gặp khi chạy thử UI trên DB sao từ Supabase: "Quét tái tục ngay" trả 500 —
--   null value in column "created_at" of relation "leads" violates not-null constraint.
-- Bảng do Hibernate dựng ở Supabase có created_at / updated_at NOT NULL nhưng KHÔNG có mặc định
-- (entity tự gán trong @PrePersist). Câu INSERT viết tay (job, service dùng SQL) không đi qua
-- entity nên hỏng — DB test dựng từ V0 có mặc định nên test không bắt được.
--
-- Code đã ghi rõ hai cột ở mọi câu INSERT viết tay hiện có; migration này là lưới cho những câu
-- về sau: cột nào tên created_at / updated_at, NOT NULL, kiểu timestamp mà chưa có mặc định thì
-- đặt DEFAULT now(). Không đổi dữ liệu, không đổi kiểu, chạy lại được.
-- =============================================================================
DO $$
DECLARE r record;
BEGIN
    FOR r IN
        SELECT c.table_name, c.column_name
          FROM information_schema.columns c
          JOIN information_schema.tables t
            ON t.table_schema = c.table_schema AND t.table_name = c.table_name AND t.table_type = 'BASE TABLE'
         WHERE c.table_schema = 'public'
           AND c.column_name IN ('created_at', 'updated_at')
           AND c.is_nullable = 'NO'
           AND c.column_default IS NULL
           AND c.data_type IN ('timestamp with time zone', 'timestamp without time zone')
    LOOP
        EXECUTE format('ALTER TABLE public.%I ALTER COLUMN %I SET DEFAULT now()', r.table_name, r.column_name);
    END LOOP;
END $$;
