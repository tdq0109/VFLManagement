-- Chiều phiếu tiền: một bộ từ vựng duy nhất `receipt` / `refund` (baseline V0).
--
-- Supabase (DB gốc) dùng `inbound` / `outbound` và CHECK ck_payments_direction chỉ nhận hai
-- giá trị đó. Toàn bộ code thu tiền (PaymentService, hợp đồng, Lead) ghi `receipt`, và các view
-- đối soát / số dư lọc `receipt` — nên trên Supabase: ghi phiếu thu hỏng ở CHECK (màn hình chỉ
-- báo "A conflicting record already exists"), còn 2 phiếu thu cũ không lọt vào view nào.
--
-- File này đổi dữ liệu cũ sang từ vựng repo và thay các CHECK của payments bằng bộ của V0.
-- Trên DB dựng từ repo (đã có ck_payments_1..6) nó không đổi gì.

-- 1. Dữ liệu: chỉ đổi khi còn ràng buộc cũ (tức DB gốc Supabase).
ALTER TABLE public.payments DROP CONSTRAINT IF EXISTS ck_payments_direction;
UPDATE public.payments SET direction = 'receipt' WHERE direction = 'inbound';
UPDATE public.payments SET direction = 'refund' WHERE direction = 'outbound';

-- 2. Ràng buộc: thay bộ hẹp của Supabase bằng bộ của baseline khi chưa có.
DO $$
DECLARE co_v0 boolean := EXISTS (SELECT 1 FROM pg_constraint
                                  WHERE conrelid = 'public.payments'::regclass AND conname = 'ck_payments_1');
BEGIN
    IF NOT co_v0 THEN
        ALTER TABLE public.payments DROP CONSTRAINT IF EXISTS ck_payments_method;
        ALTER TABLE public.payments DROP CONSTRAINT IF EXISTS ck_payments_status;
        ALTER TABLE public.payments
            ADD CONSTRAINT ck_payments_1 CHECK (direction IN ('receipt', 'refund')),
            ADD CONSTRAINT ck_payments_2 CHECK (method IN ('cash', 'bank_transfer', 'card', 'other')),
            ADD CONSTRAINT ck_payments_3 CHECK (status IN ('pending', 'confirmed', 'failed', 'void')),
            ADD CONSTRAINT ck_payments_4 CHECK (amount > 0),
            -- Phiếu hoàn phải trỏ về phiếu thu gốc; phiếu thu thì không.
            ADD CONSTRAINT ck_payments_5 CHECK ((direction = 'receipt' AND original_payment_id IS NULL)
                                                OR (direction = 'refund' AND original_payment_id IS NOT NULL)),
            ADD CONSTRAINT ck_payments_6 CHECK (original_payment_id IS NULL OR original_payment_id <> id);
    END IF;
END $$;
