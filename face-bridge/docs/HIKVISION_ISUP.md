# Máy Hikvision (DS-K1T670…) nối CRM qua ISUP 5.0

Máy Hikvision không có MQTT như máy Dahahi. Để không phải đặt máy tính ở CLB, máy **tự nối ra VPS** bằng giao thức
ISUP 5.0 của Hikvision. Trên VPS, `face-bridge` chạy ở chế độ `DEVICE_PROTOCOL=isup` (dịch vụ `face-isup`) và làm
đúng vai trò của bridge Dahahi:

| Việc | Cách làm |
|---|---|
| Hội viên vào cửa / nhân viên chấm công | Sự kiện ACS của máy → webhook `attendance.recognized` (dạng `RecPush`) → CRM xử lý như máy Dahahi |
| Đăng ký khuôn mặt từ CRM | Lệnh `EditPerson` → ISAPI `UserInfo/SetUp` + `FDLib/FDSetUp` (máy tải ảnh qua URL tạm, 10 phút) |
| Rút đồng ý / xoá người | Lệnh `DelPerson` → ISAPI `UserInfoDetail/Delete` |
| Trạng thái kết nối | Máy đăng ký / ngắt ISUP → `device.online` / `device.lost` |

CRM không phải sửa gì: máy khai báo ở **Cài đặt › Máy khuôn mặt** với S/N = **Device ID** đặt trên máy (vd `VFLHIK01`).

## Cổng (máy Hikvision → VPS)

| Cổng (production / test) | Dịch vụ |
|---|---|
| 7660 / 17660 | CMS: đăng ký ISUP, lệnh ISAPI |
| 7663 / 17663 | AMS: sự kiện (MQTT của ISUP 5.0) |
| 6120 / 16120 | SS: máy tải ảnh sự kiện lên đây **rồi mới gửi sự kiện** — thiếu cổng này thì không có sự kiện nào về. Ảnh bị bỏ, không lưu |
| 7680 / 17680 | Ảnh khuôn mặt cho lệnh đăng ký (chỉ URL ngẫu nhiên, hết hạn sau 10 phút) |

Mở TCP các cổng trên ở firewall của nhà cung cấp VPS. `ufw` không chặn được cổng Docker publish.

## Cài đặt trên VPS

1. **SDK ISUP chính thức** (không có trong repo / ảnh Docker vì là phần mềm độc quyền của Hikvision): tải *ISUP SDK*
   bản **Linux 64** ở open.hikvision.com (cần tài khoản), giải nén thư mục chứa `libHCISUPCMS.so`, `libHCISUPAlarm.so`,
   `libHCISUPSS.so`, `libcrypto.so.1.1`, `libssl.so.1.1`, `libsqlite3.so`, `HCAapSDKCom/` vào `FACE_ISUP_SDK_DIR`
   (mặc định `/opt/vfl/isup-sdk`). Gói SDK có thể kèm `libcrypto.so`/`libssl.so` bản OpenSSL 1.0.2; khi khởi động,
   container tự dùng bản 1.1 (`scripts/docker-entrypoint.sh`), không cần sửa thư mục SDK.
2. `.env`: `COMPOSE_PROFILES` thêm `face-isup`; `DEPLOY_SERVICES` thêm `face-isup` (bản test: `vfl-test-face-isup`);
   điền `FACE_ISUP_PUBLIC_HOST` (tên miền trỏ về VPS, vd `erp.vfl.vn` / `test.vfl.vn`, hoặc IP public),
   `FACE_ISUP_KEY` (8–16 ký tự). Cần `CRM_FACE_WEBHOOK_SECRET`.
   SDK chỉ nhận IP cho địa chỉ báo động / ảnh gửi xuống máy, nên gateway tự phân giải tên miền ra IPv4 **một lần
   lúc khởi động** (log: `dia chi bao may erp.vfl.vn (14.225.198.70)`). Đổi bản ghi DNS thì restart `face-isup`.
3. Deploy lại. Kiểm tra: `curl -s http://127.0.0.1:8091/health` (bản test `8191`) → `"mqtt_connected": true`.

## Cấu hình trên máy Hikvision

Trang web của máy → **Mạng → Truy cập nền tảng (Platform Access) → ISUP**:

| Ô | Giá trị |
|---|---|
| Bật | ✓ |
| Phiên bản | 5.0 |
| Kiểu địa chỉ | Tên miền (hoặc IP) |
| Địa chỉ máy chủ | `FACE_ISUP_PUBLIC_HOST`, vd `erp.vfl.vn` |
| Cổng | 7660 (test: 17660) |
| Device ID | S/N khai báo trong CRM, vd `VFLHIK01` |
| Khoá (ISUP key) | `FACE_ISUP_KEY` |

Sau ~10 giây: `curl -s http://127.0.0.1:8091/devices/status` thấy máy `online`, màn Thiết bị trong CRM "Đang kết nối".

Mục **Giám sát ISUP** (trung tâm báo động: IP, URL `/`, cổng 7663 / test 17663) do gateway gửi xuống lúc máy đăng ký,
không cần điền tay; ô này luôn hiện **IP** đã phân giải từ `FACE_ISUP_PUBLIC_HOST`, sửa tay sẽ bị ghi đè.

## Lưu ý đã gặp khi thử trên máy thật (01/12/2026, firmware V3.18.0)

- **Mã người trên máy không nhận dấu `-`**: bridge đổi `CUS-7413` → `CUS7413` khi đẩy xuống và đổi lại khi gửi sự kiện
  về CRM (tra bảng `isup_persons` trước, không có thì chèn lại dấu `-`).
- Người phải có **quyền cửa 1** (`doorRight`, `RightPlan`), nếu không máy nhận ra nhưng báo "không có quyền" (0x6).
  Bridge luôn đặt quyền này, hiệu lực tới 2037.
- Sau khi bật ISUP, máy **gửi bù sự kiện cũ** (`currentEvent=false`). Sự kiện cũ hơn `ISUP_BACKLOG_MAX_HOURS`
  (mặc định 24 giờ) bị bỏ qua, không gửi CRM.
- Chỉ sự kiện có người (xác thực mặt thành công 0x4b, thất bại / không quyền / hết hạn) được gửi CRM; sự kiện cửa,
  chống tháo… chỉ đếm trong `/health`.
- Máy chỉ nối được **một** nền tảng ISUP: chuyển từ test sang production là đổi địa chỉ / cổng trên máy.
- Chạy thử trên Windows + Docker Desktop với WSL `networkingMode=mirrored`: cần thêm rule `New-NetFirewallHyperVRule`
  cho các cổng trên thì máy trong LAN mới gọi vào được container.
