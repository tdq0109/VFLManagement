# Thanh toán online VNPAY / MoMo

Nhân viên tạo link hoặc mã QR trên phiếu thu hợp đồng; khách trả; cổng báo tiền về (IPN); hệ thống tự ghi phiếu thu BN- qua đường thu tiền hợp đồng sẵn có. Hoàn tiền vẫn nhập tay (PAY-09).

## Luồng
1. Màn hợp đồng → Ghi phiếu thu → khối "Thanh toán online" → chọn VNPAY hoặc MoMo. Số tiền lấy từ ô số tiền, không vượt phần còn phải thu.
2. `POST /api/v1/contracts/{id}/online-payments` tạo dòng `online_payment_intents` (hết hạn 15 phút), trả link và nội dung QR.
3. Cổng gọi `GET /api/v1/integrations/vnpay/ipn` hoặc `POST /api/v1/integrations/momo/ipn`. Backend kiểm chữ ký HMAC, kiểm số tiền, đặt `status = paid`.
4. Màn thu tiền hỏi trạng thái mỗi 3 giây; thấy `paid` thì gọi `POST …/online-payments/{mã}/receipt`. Khoá chống lặp là `online:<mã giao dịch>`, nên gọi lại không ghi hai phiếu.
5. Khách đóng trang trước khi màn thu tiền kịp ghi: dòng vẫn `paid` nhưng `recorded_at` trống. Mở lại phiếu thu của hợp đồng đó và ghi tay như thường.

## Cấu hình (biến môi trường, không ghi vào repo)
| Biến | Ý nghĩa |
|---|---|
| `CRM_PUBLIC_BASE_URL` | Địa chỉ công khai của backend, ví dụ `https://erp.vfl.vn`. Cổng gọi IPN và đưa khách về đây. |
| `CRM_VNPAY_TMN_CODE`, `CRM_VNPAY_HASH_SECRET` | Merchant VNPAY. `CRM_VNPAY_PAY_URL` mặc định là sandbox. |
| `CRM_MOMO_PARTNER_CODE`, `CRM_MOMO_ACCESS_KEY`, `CRM_MOMO_SECRET_KEY` | Merchant MoMo. `CRM_MOMO_ENDPOINT` mặc định là sandbox. |

Một merchant cho cả công ty. Biến trống thì tạo link báo "chưa cấu hình cổng".

## Triển khai
- Chạy migration V82.
- Caddy: đường `/api/v1/integrations/*` phải đi thẳng vào backend như `/api/v1/tich-hop/*` (đã sửa `deploy/Caddyfile` và `deploy/test/test.caddy`; trên VPS sửa tay rồi `caddy reload`).
- Đăng ký địa chỉ IPN với cổng: VNPAY `…/api/v1/integrations/vnpay/ipn`; MoMo gửi `ipnUrl` theo từng giao dịch.
- Mã giao dịch có dạng `VFL<mã tenant>-<14 ký tự>`; IPN tra tenant từ tiền tố. Chữ ký được kiểm trước khi tra.

## Chưa làm
- Khách tự trả trong Mini App.
- Gọi API hoàn tiền của cổng.
- Cấu hình merchant theo từng CLB hoặc theo tenant trong CSDL.
