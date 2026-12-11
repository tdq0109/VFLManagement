# Thông báo đẩy (Web Push) cho bản Mobile

Nhân viên và HLV bật thông báo ở trang `/m` của bản Mobile. Máy chủ gửi thẳng tới trình duyệt / app đã cài
theo chuẩn Web Push (VAPID), không qua dịch vụ trả phí nào.

## Bật trên máy chủ

1. Tạo cặp khoá VAPID một lần (máy nào có Node cũng được):
   `npx web-push generate-vapid-keys`
2. Đặt biến môi trường cho backend (file `.env` của `deploy/`), **không** ghi vào repo:
   - `CRM_VAPID_PUBLIC_KEY` — khoá công khai
   - `CRM_VAPID_PRIVATE_KEY` — khoá bí mật
   - `CRM_VAPID_SUBJECT` — `mailto:` hoặc `https:` để các dịch vụ push liên hệ (trống thì dùng `CRM_PUBLIC_BASE_URL`)
3. Chạy migration V84 (`push_subscriptions`, `push_outbox`).
4. Khởi động lại backend. Để trống hai khoá thì tắt thông báo đẩy; thông báo trong app vẫn chạy.

Đổi cặp khoá thì mọi thiết bị đã bật phải bật lại.

Backend phải gọi ra được Internet tới: `fcm.googleapis.com` (Chrome, Android), `*.push.apple.com` (iPhone,
Safari), `updates.push.services.mozilla.com` (Firefox), `*.notify.windows.com` (Edge trên Windows). Địa chỉ khác
bị từ chối.

## Trên thiết bị

- Android / máy tính: mở trang qua HTTPS, vào `/m`, bấm **Bật** ở thẻ thông báo.
- iPhone (iOS 16.4 trở lên): phải **Thêm vào Màn hình chính** trước, mở app từ màn hình chính rồi mới bật được.
- Bấm **Gửi thử** để kiểm tra.

## Đang gửi những gì

**Mọi thông báo mới trong chuông** đều được đẩy lên điện thoại của người nhận (nếu người đó đã bật): lead mới /
chưa giao / quá SLA / quá hạn chăm sóc, lịch PT chờ xác nhận, yêu cầu chờ duyệt, gói sắp hết hạn / hết hạn / hết
buổi, trả góp quá hạn, hội viên vắng lâu, sinh nhật hội viên, nhắc gửi nhật ký. Bấm thông báo mở đúng màn như bấm
trong chuông (`PushLinks.java` ↔ `manXuLy` trong `frontend/src/features/thong-bao/api.ts` — sửa cả hai).

Chống làm phiền:

- **Giờ yên lặng 22:00–07:00**: không gửi; tin chờ tới 07:00 rồi mới đi. Tin chờ quá một ngày thì bỏ.
- **Gộp tin**: một người có từ 3 tin chờ trở lên trong cùng lượt thì nhận một tin "N thông báo mới" (mở trang `/m`).
- Chỉ thông báo MỚI mới đẩy; việc còn mở mà job quét lại không đẩy lần nữa.

Riêng nhắc nhật ký:

| Sự kiện | Ai nhận | Khi nào |
|---|---|---|
| Nhắc gửi nhật ký (tự động) | Nhân viên chưa gửi nhật ký hôm nay | 10 phút sau khi ca cuối trong ngày kết thúc; người không có ca mà đã chấm công vào thì từ 21:00. Mỗi ngày một lần |
| Nhắc gửi nhật ký (quản lý bấm) | Nhân viên được nhắc | Màn Nhật ký đội ngũ › Nhắc; mỗi người mỗi ngày tối đa một lần trong 60 phút |

Lời nhắc nhật ký tự đóng trong chuông khi nhân viên gửi nhật ký.

Chỉnh: `crm.jobs.push.quiet-start` / `quiet-end` (mặc định `22:00` / `07:00`, đặt bằng nhau để tắt giờ yên lặng),
`crm.jobs.work-log-reminder.after-shift-minutes` (mặc định 10), `crm.jobs.work-log-reminder.evening-time`
(mặc định `21:00`). Tắt job: `crm.jobs.work-log-reminder.enabled=false`, `crm.jobs.push.enabled=false`.
