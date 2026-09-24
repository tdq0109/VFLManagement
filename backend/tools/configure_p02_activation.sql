-- P02 — chính sách kích hoạt gói hội viên.
--
--   psql "<chuỗi kết nối>" -v tenant=1 -f tools/configure_p02_activation.sql
--
-- ════════════════════════════════════════════════════════════════════
-- Vì sao phải cấu hình mới kích hoạt được
-- ════════════════════════════════════════════════════════════════════
--
-- `ActivationPolicyProvider` đòi `configured: true` một cách TƯỜNG MINH. Một khối điền dở bị
-- coi như chưa có, và mọi lời gọi phải hiểu "chưa cấu hình" là TỪ CHỐI, không phải "cho phép
-- với giá trị mặc định". Đó là lý do trước khi chạy file này, màn Hội viên báo:
--
--   "Chưa cấu hình chính sách P02: chưa biết có bắt buộc hợp đồng đã ký hay không"
--   "… chưa biết mức nợ nào chặn kích hoạt"
--   "… chưa biết ngày hiệu lực tính từ đâu"
--
-- Hệ thống từ chối đoán thay nghiệp vụ. Ba câu đó là ba câu hỏi thật, và file này là câu trả
-- lời — do chủ dự án chốt ngày 24/09.
--
-- ════════════════════════════════════════════════════════════════════
-- Nội dung chính sách
-- ════════════════════════════════════════════════════════════════════
--
--   contractRequired      true   Gói chỉ sống khi hợp đồng đã ký. Khớp quyết định "hội viên
--                                và gói chỉ sinh từ hợp đồng".
--   debtBlocksActivation  true   Còn nợ đến hạn thì không kích hoạt.
--   startDateRule         ACTIVATION_TIME
--                                Hiệu lực tính từ THỜI ĐIỂM kích hoạt, không nhận ngày chỉ
--                                định. Với luồng "Done hợp đồng = kích hoạt luôn" thì thời
--                                điểm ấy chính là lúc xác nhận đã thu đủ tiền.
--
-- KHÔNG đặt `minPaymentRatio`: bỏ trống nghĩa là dùng snapshot của chính gói
-- (`activation_payment_ratio_snapshot`, hiện là 100%). Đặt một con số ở đây sẽ GHI ĐÈ ngưỡng
-- đã chụp lúc bán cho mọi gói, kể cả gói bán theo chính sách cũ — tức đổi điều kiện của một
-- hợp đồng sau khi nó đã ký.

BEGIN;

-- Hợp nhất bằng toán tử `||`, KHÔNG dùng jsonb_set.
--
-- `jsonb_set(settings, '{membership,activation}', …, true)` chỉ tạo được khoá CUỐI; nhánh cha
-- `membership` phải tồn tại sẵn. Với `settings = '{}'` thì nó trả về nguyên bản — câu lệnh
-- chạy không lỗi và không đổi gì. Bản đầu của file này mắc đúng lỗi đó.
--
-- `||` ở hai tầng giữ nguyên các khoá khác: khoá khác trong `settings` (ví dụ `member` của
-- P01) và khoá khác trong `membership`.
UPDATE tenants
   SET settings = COALESCE(settings, '{}'::jsonb)
                  || jsonb_build_object('membership',
                       COALESCE(settings -> 'membership', '{}'::jsonb)
                       || jsonb_build_object('activation',
                            jsonb_build_object(
                                'configured',           true,
                                'contractRequired',     true,
                                'debtBlocksActivation', true,
                                'startDateRule',        'ACTIVATION_TIME'
                            ))),
       updated_at = now()
 WHERE id = :tenant;

COMMIT;

-- Kiểm: chính sách đọc ra đúng chưa.
SELECT id,
       settings #> '{membership,activation}' AS p02
  FROM tenants
 WHERE id = :tenant;

-- Gói nào đang chờ kích hoạt, và hợp đồng nào của nó.
SELECT m.membership_no, m.status, c.contract_no, c.workflow_status
  FROM memberships m
  JOIN order_items oi ON oi.id = m.order_item_id
  JOIN contracts   c  ON c.order_id = oi.order_id
 WHERE m.tenant_id = :tenant
   AND m.status <> 'active'
 ORDER BY m.membership_no;
