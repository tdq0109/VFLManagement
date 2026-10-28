-- =============================================================================
-- V41 — Đối soát ca thu ngân (PAY-15) và luật đặt lịch PT (PTB-02), 22/10/2026
--
-- 1. PAY-15 / AC-036 / BR-65: ca thu ngân đi Mở → Đã chốt → ĐÃ ĐỐI SOÁT. Người thứ hai (Quản lý CLB
--    hoặc Kế toán, quyền SHIFT_RECONCILE) đối soát và xác nhận; người đối soát phải KHÁC người thu
--    (SELF_RECONCILE_NOT_ALLOWED). "Đã đối soát" = status 'closed' + reconciled_at — không thêm giá
--    trị status mới để mọi chỗ đang đọc 'open' / 'closed' giữ nguyên nghĩa.
--    Chốt ngày (kế toán) đòi mọi ca trong ngày đã đối soát.
--
-- 2. PTB-02: tham số theo CLB, mặc định SRS mục 9:
--      RV-T10  đặt lịch PT xa nhất 14 ngày tới           → max_advance_days
--      RV-T36  tối đa 5 buổi / ngày / khách (dịch vụ tính buổi) → max_daily_sessions
--    (RV-T36 SRS đặt theo dịch vụ; lịch PT là dịch vụ tính buổi duy nhất của chạy thử nên giữ ở luật
--     PT của CLB — cùng chỗ với các luật thời gian khác của V29 / V38.)
--
-- Chạy lại được.
-- =============================================================================
SET search_path = public, pg_catalog;

-- ═══════════════════ 1. Đối soát ca ═══════════════════

ALTER TABLE public.cash_sessions ADD COLUMN IF NOT EXISTS reconciled_at timestamptz;
ALTER TABLE public.cash_sessions ADD COLUMN IF NOT EXISTS reconciled_by bigint REFERENCES public.users (id);
ALTER TABLE public.cash_sessions ADD COLUMN IF NOT EXISTS reconcile_note text;

ALTER TABLE public.cash_sessions DROP CONSTRAINT IF EXISTS ck_cash_sessions_reconcile_pair;
ALTER TABLE public.cash_sessions ADD CONSTRAINT ck_cash_sessions_reconcile_pair
    CHECK ((reconciled_at IS NULL) = (reconciled_by IS NULL));

ALTER TABLE public.cash_sessions DROP CONSTRAINT IF EXISTS ck_cash_sessions_reconcile_closed;
ALTER TABLE public.cash_sessions ADD CONSTRAINT ck_cash_sessions_reconcile_closed
    CHECK (reconciled_at IS NULL OR (status = 'closed' AND reconciled_at >= closed_at));

-- AC-036: lưới cuối ở DB — dù đường ghi nào cũng không đối soát được ca của chính mình.
ALTER TABLE public.cash_sessions DROP CONSTRAINT IF EXISTS ck_cash_sessions_not_self_reconcile;
ALTER TABLE public.cash_sessions ADD CONSTRAINT ck_cash_sessions_not_self_reconcile
    CHECK (reconciled_by IS NULL OR reconciled_by <> cashier_user_id);

COMMENT ON COLUMN public.cash_sessions.reconciled_by IS
    'PAY-15: người đối soát (SHIFT_RECONCILE), khác người thu (cashier_user_id).';

-- ═══════════════════ 2. Luật đặt lịch PT ═══════════════════

ALTER TABLE public.pt_booking_policies ADD COLUMN IF NOT EXISTS max_advance_days integer NOT NULL DEFAULT 14;
ALTER TABLE public.pt_booking_policies ADD COLUMN IF NOT EXISTS max_daily_sessions integer NOT NULL DEFAULT 5;

ALTER TABLE public.pt_booking_policies DROP CONSTRAINT IF EXISTS ck_ptbp_max_advance_days;
ALTER TABLE public.pt_booking_policies ADD CONSTRAINT ck_ptbp_max_advance_days CHECK (max_advance_days > 0);
ALTER TABLE public.pt_booking_policies DROP CONSTRAINT IF EXISTS ck_ptbp_max_daily_sessions;
ALTER TABLE public.pt_booking_policies ADD CONSTRAINT ck_ptbp_max_daily_sessions CHECK (max_daily_sessions > 0);
