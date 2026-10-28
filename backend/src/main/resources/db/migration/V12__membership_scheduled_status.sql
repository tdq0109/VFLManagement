-- Trạng thái `scheduled`: gói đã chốt xong nhưng hiệu lực bắt đầu ở tương lai.
--
-- ════════════════════════════════════════════════════════════════════
-- Vì sao `active` với valid_from tương lai là không đủ
-- ════════════════════════════════════════════════════════════════════
--
-- P02 cho phép `startDateRule = REQUESTED_DATE`, tức khách mua hôm nay và bắt đầu tập từ ngày
-- 1 tháng sau. Trước migration này, gói ấy được đặt thẳng `active` với `valid_from` ở tương
-- lai — và mọi truy vấn trong hệ thống hỏi "gói này sống chưa" bằng cách so `status = 'active'`
-- thì trả lời SAI:
--
--   · Màn Hội viên hiện "Đang hiệu lực" cho một gói khách chưa dùng được.
--   · Báo cáo đếm gói đang chạy bị thổi lên.
--   · Chỉ các truy vấn có kèm `valid_from <= now` (check-in, booking) là đúng — nhưng chúng
--     đúng vì lý do khác, và việc đó che mất cái sai của những chỗ còn lại.
--
-- `scheduled` làm câu hỏi ấy trả lời được bằng chính cột trạng thái. §5.2/§6.2/§8.3 của thiết
-- kế gọi đúng tên này.
--
-- ════════════════════════════════════════════════════════════════════
-- Ai đổi `scheduled` → `active`
-- ════════════════════════════════════════════════════════════════════
--
-- `MembershipScheduleService.kichHoatDenHan()`, chạy theo lịch và gọi được bằng tay. KHÔNG
-- dùng trigger DB: việc chuyển trạng thái phải có dấu vết ở `audit_logs` và phải đếm được ở
-- phần đối soát, hai thứ một trigger không làm.

-- ── 1. Cho phép giá trị mới ─────────────────────────────────────────
ALTER TABLE memberships DROP CONSTRAINT IF EXISTS ck_memberships_1;
ALTER TABLE memberships
    ADD CONSTRAINT ck_memberships_1
    CHECK (status IN ('pending', 'scheduled', 'active', 'frozen', 'expired',
                      'cancelled', 'exhausted'));

-- ── 2. `scheduled` cũng phải có đủ mốc thời gian ─────────────────────
--
-- Một gói đã hẹn ngày mà không biết ngày nào thì không ai kích hoạt nó được. Cùng lý do
-- `ck_membership_active_dates` đòi ba cột ấy cho `active`.
ALTER TABLE memberships DROP CONSTRAINT IF EXISTS ck_membership_active_dates;
ALTER TABLE memberships
    ADD CONSTRAINT ck_membership_active_dates
    CHECK (status NOT IN ('scheduled', 'active', 'frozen', 'expired', 'exhausted')
           OR (activated_at IS NOT NULL AND valid_from IS NOT NULL AND valid_until IS NOT NULL));

-- ── 3. Mốc hẹn ──────────────────────────────────────────────────────
--
-- Bằng `valid_from` ở mọi trường hợp hiện có, nhưng là hai khái niệm khác nhau và sẽ tách ra
-- khi có nghiệp vụ "dời ngày bắt đầu": `valid_from` là thứ tính hạn dùng, còn cột này là thứ
-- job đối soát quét. Tách sẵn để job không phải đoán ý của `valid_from`.
ALTER TABLE memberships
    ADD COLUMN IF NOT EXISTS scheduled_activation_at timestamptz;

-- Có hẹn thì phải ở trạng thái đã hẹn, và ngược lại. Không có ràng buộc này thì một gói
-- `active` mang mốc hẹn cũ sẽ bị job quét lại và kích hoạt lần hai.
ALTER TABLE memberships DROP CONSTRAINT IF EXISTS ck_memberships_scheduled_at;
ALTER TABLE memberships
    ADD CONSTRAINT ck_memberships_scheduled_at
    CHECK ((status = 'scheduled') = (scheduled_activation_at IS NOT NULL));

-- Job quét đúng những gói đã tới hạn. Partial index vì `scheduled` là thiểu số.
CREATE INDEX IF NOT EXISTS ix_memberships_scheduled_due
    ON memberships (tenant_id, scheduled_activation_at)
 WHERE status = 'scheduled';

COMMENT ON COLUMN memberships.scheduled_activation_at IS
    'Thời điểm gói hẹn bắt đầu có hiệu lực. Chỉ có giá trị khi status = ''scheduled''.';
