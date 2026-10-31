-- =============================================================================
-- V51 — Tập thử PT F0 / FA cho hội viên (31/10/2026)
--
-- Trước đây F0 / FA chỉ đặt được cho lead đang mở (buổi thử thứ nhất / thứ hai của lead), nên hội viên đã
-- chốt không đặt được. Từ bản này:
--   * Hội viên (khách đang có gói hiệu lực): 1 F0 + 1 FA mỗi chu kỳ 3 tháng (neo vào members.joined_at).
--     Buổi ghi trial_customer_type 'NEW MBS' (chu kỳ đầu) / 'MBS ON FLOOR', gắn lead "Bán thêm" nhu cầu PT
--     (tự mở nếu khách chưa có) — lead đó sống qua nhiều chu kỳ nên có nhiều F0 theo thời gian.
--   * Buổi thử huỷ / vắng không tính suất, đặt lại được (thao tác ngay ở Lịch PT).
--
-- ux_bookings_lead_trial_session (V6) chặn hai buổi cùng số trên một lead với MỌI trạng thái → huỷ F0 rồi
-- đặt lại, hay F0 của chu kỳ sau, đều vỡ index. Dựng lại: chỉ áp cho buổi thử của khách tiềm năng
-- (trial_customer_type trống) còn hiệu lực. Suất của hội viên do ứng dụng kiểm (khoá dòng khách).
-- Chạy lại được.
-- =============================================================================
SET search_path = public, pg_catalog;

DROP INDEX IF EXISTS public.ux_bookings_lead_trial_session;

CREATE UNIQUE INDEX IF NOT EXISTS ux_bookings_lead_trial_session
    ON public.bookings (tenant_id, lead_id, trial_session_no)
    WHERE lead_id IS NOT NULL AND trial_session_no IS NOT NULL
      AND trial_customer_type IS NULL
      AND status NOT IN ('cancelled', 'no_show');

COMMENT ON COLUMN public.bookings.trial_customer_type IS
    'Buổi tập thử: NULL = khách tiềm năng (suất theo lead); NEW MBS = hội viên chu kỳ 3 tháng đầu; MBS ON FLOOR = hội viên các chu kỳ sau (V51).';
