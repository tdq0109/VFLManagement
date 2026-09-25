-- Ngày bắt đầu hiệu lực mà người bán đã hẹn với khách.
--
-- ════════════════════════════════════════════════════════════════════
-- Vì sao cần một cột, không chỉ cần một ô trên form
-- ════════════════════════════════════════════════════════════════════
--
-- Form hợp đồng đã có ô "Ngày bắt đầu hiệu lực" từ lâu, và nó hoạt động đúng như một ô nhập:
-- nhận giá trị, hiển thị lại, validate so với ngày kết thúc. Nhưng giá trị ấy KHÔNG đi đâu cả
-- — `sangDonHang` không gửi nó lên, và không cột nào lưu nó.
--
-- Hệ quả đo được (kiểm thử UI 25/09, F-04): nhập 26/09 trên form, nhưng khi thu đủ tiền thì
-- gói MEM-000006 kích hoạt ngay 25/09 với `scheduled_activation_at` rỗng. Trạng thái
-- `scheduled` của V12 vì thế KHÔNG THỂ đạt tới từ giao diện — backend có đủ cơ chế, còn đường
-- dẫn dữ liệu thì đứt ở đoạn đầu.
--
-- ════════════════════════════════════════════════════════════════════
-- Đặt ở order_items, không ở contracts
-- ════════════════════════════════════════════════════════════════════
--
-- Mỗi DÒNG đơn sinh ra một (hoặc nhiều) gói, và ngày bắt đầu là thuộc tính của GÓI. Một hợp
-- đồng bán hai gói với hai ngày bắt đầu khác nhau là chuyện bình thường — thẻ tập từ tháng sau
-- kèm gói PT dùng ngay. Đặt ở `contracts` sẽ khoá hai gói ấy vào cùng một ngày và cần một cuộc
-- di trú khi nghiệp vụ ấy xuất hiện.
--
-- Form hiện chỉ có MỘT ô, nên nó điền cùng giá trị cho mọi dòng. Đó là giới hạn của giao diện,
-- không phải của dữ liệu.
--
-- ════════════════════════════════════════════════════════════════════
-- NULL nghĩa là gì
-- ════════════════════════════════════════════════════════════════════
--
-- NULL = không hẹn = hiệu lực từ thời điểm kích hoạt. Đây là mặc định và là hành vi của mọi
-- dòng đơn đã có. KHÔNG dùng một ngày mặc định nào: một ngày mặc định sẽ biến mọi hợp đồng cũ
-- thành "đã hẹn ngày" và đẩy chúng vào luồng `scheduled`.

ALTER TABLE order_items
    ADD COLUMN IF NOT EXISTS requested_start_at timestamptz;

COMMENT ON COLUMN order_items.requested_start_at IS
    'Ngày bắt đầu hiệu lực người bán hẹn với khách. NULL = hiệu lực từ thời điểm kích hoạt.';
