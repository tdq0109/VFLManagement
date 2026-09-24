-- Vì sao một gói chưa kích hoạt được — GHI LẠI, thay vì chỉ trả về một lần rồi quên.
--
-- ════════════════════════════════════════════════════════════════════
-- Vấn đề
-- ════════════════════════════════════════════════════════════════════
--
-- Từ 24/09, lệnh "Xác nhận đã thanh toán" tự kích hoạt gói. Khi P02 hoặc một điều kiện khác
-- chặn, lý do đi về trong `vuongMacKichHoat` của CHÍNH lời gọi đó — và biến mất ngay sau khi
-- toast tắt. Người mở lại màn Hội viên ngày hôm sau chỉ thấy "Chờ kích hoạt", không biết
-- vướng gì, không biết đã thử lúc nào, và không có cách nào thử lại ngoài việc đi tìm hợp
-- đồng rồi bấm lại một nút đã báo thành công.
--
-- Tính điều kiện lại tại chỗ mỗi lần mở màn thì đọc được lý do HIỆN TẠI, nhưng không trả lời
-- được "đã thử chưa, lúc nào" — và đó mới là câu người vận hành hỏi.
--
-- ════════════════════════════════════════════════════════════════════
-- Ba cột, không phải một bảng
-- ════════════════════════════════════════════════════════════════════
--
-- Đây là TRẠNG THÁI HIỆN TẠI của một gói, không phải lịch sử: mỗi lần thử ghi đè lần trước.
-- Lịch sử đã có chỗ của nó trong `audit_logs`. Một bảng riêng sẽ đặt ra câu hỏi "dòng nào là
-- dòng mới nhất" ở mọi truy vấn đọc, đổi lấy thứ audit_logs đang giữ rồi.
--
--   activation_block_code    Mã ổn định để FE rẽ nhánh (BENEFITS_READY, PAYMENT_RATIO, …).
--                            NULL = không vướng gì, hoặc chưa từng thử.
--   activation_block_detail  Câu tiếng Việt đọc được, cho người vận hành.
--   last_activation_attempt_at
--                            Lần thử GẦN NHẤT. Phân biệt "chưa ai thử" với "đã thử và hỏng" —
--                            hai tình huống cùng cho status = 'pending'.
--
-- `scheduled_activation_at` KHÔNG có ở đây. Nó thuộc về giai đoạn "hiệu lực tương lai", chưa
-- chốt nghiệp vụ; thêm một cột không ai ghi vào sẽ thành một lời hứa mà mã không giữ.

ALTER TABLE memberships
    ADD COLUMN IF NOT EXISTS activation_block_code       varchar(40),
    ADD COLUMN IF NOT EXISTS activation_block_detail     text,
    ADD COLUMN IF NOT EXISTS last_activation_attempt_at  timestamptz;

-- Có mã thì phải có lý do đọc được, và ngược lại: một mã trần không giúp được người vận hành,
-- còn một câu mô tả không có mã thì FE không rẽ nhánh được.
ALTER TABLE memberships
    DROP CONSTRAINT IF EXISTS ck_memberships_activation_block;
ALTER TABLE memberships
    ADD CONSTRAINT ck_memberships_activation_block
    CHECK ((activation_block_code IS NULL) = (activation_block_detail IS NULL));

-- Gói đang mắc, mới nhất trước. Truy vấn của màn "Chờ kích hoạt" và của báo cáo vận hành đều
-- đi qua đây; partial index vì tuyệt đại đa số gói không vướng gì.
CREATE INDEX IF NOT EXISTS ix_memberships_activation_block
    ON memberships (tenant_id, activation_block_code, last_activation_attempt_at DESC)
 WHERE activation_block_code IS NOT NULL;

COMMENT ON COLUMN memberships.activation_block_code IS
    'Mã điều kiện chặn kích hoạt ở lần thử gần nhất (ConditionCode). NULL = không vướng.';
COMMENT ON COLUMN memberships.activation_block_detail IS
    'Lý do đọc được của activation_block_code, cho người vận hành.';
COMMENT ON COLUMN memberships.last_activation_attempt_at IS
    'Lần thử kích hoạt gần nhất. NULL = chưa ai thử.';

-- ════════════════════════════════════════════════════════════════════
-- Quyền thử lại
-- ════════════════════════════════════════════════════════════════════
--
-- CHỈ ghi vào danh mục, KHÔNG cấp cho vai trò nào. Cấp quyền là quyết định của chủ dự án và là
-- dữ liệu chạy bằng script riêng (tools/grant_activation_retry.sql), không phải thứ một
-- migration tự làm thay. SchemaConformanceIT.migrationsGrantNothing canh đúng điều này.

INSERT INTO permissions (code, description)
SELECT 'MEMBERSHIP_ACTIVATION_RETRY',
       'Thử kích hoạt lại một gói đã mắc, sau khi đã sửa nguyên nhân (khai quyền lợi, cấu '
       || 'hình chính sách, thu nốt tiền). Không bỏ qua điều kiện nào.'
 WHERE NOT EXISTS (SELECT 1 FROM permissions WHERE code = 'MEMBERSHIP_ACTIVATION_RETRY');
