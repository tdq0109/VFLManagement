-- Cấu hình chính sách hội viên của một tenant — y hệt bộ đang dùng cho kiểm thử E2E.
--
--   psql "<chuỗi kết nối>" -v tenant=<id tenant> -f tools/configure_membership_policies.sql
--
--   P02 kích hoạt (settings.membership.activation) — như tools/configure_p02_activation.sql:
--       cần hợp đồng đã ký, còn nợ thì chặn kích hoạt, ngày bắt đầu = lúc kích hoạt.
--       Tỉ lệ thanh toán tối thiểu lấy từ product_versions.activation_payment_ratio.
--   P05 chuyển nhượng (settings.membership.transfer): có phí, lịch hẹn tương lai để lại cho
--       người chuyển, người nhận không bắt buộc cùng CLB.
--   Sẵn sàng sản phẩm (settings.membership.productReadiness.enforced = true): gói thiếu quyền
--       lợi / CLB bán thì chặn ngay ở dòng hợp đồng (false = chỉ ghi chú).
--
-- Chỉ ghi đè ba khối trên; các khoá khác trong settings giữ nguyên. Chạy lại không sao.

\set ON_ERROR_STOP on

BEGIN;

UPDATE tenants
   SET settings = COALESCE(settings, '{}'::jsonb)
                  || jsonb_build_object('membership',
                       COALESCE(settings -> 'membership', '{}'::jsonb)
                       || jsonb_build_object(
                            'activation', jsonb_build_object(
                                'configured',           true,
                                'contractRequired',     true,
                                'debtBlocksActivation', true,
                                'startDateRule',        'ACTIVATION_TIME'),
                            'transfer', jsonb_build_object(
                                'configured',                   true,
                                'feeApplies',                   true,
                                'futureBookingHandling',        'LEAVE_WITH_OUTGOING',
                                'requireRecipientAtSameBranch', false),
                            'productReadiness', jsonb_build_object('enforced', true))),
       updated_at = now()
 WHERE id = :tenant;

SELECT id, code, jsonb_pretty(settings -> 'membership') AS membership FROM tenants WHERE id = :tenant;

COMMIT;
