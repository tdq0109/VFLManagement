# A One — API đề xuất cho backend ERP

Bản giao diện hiện chạy bằng dữ liệu mẫu trong `src/store.tsx`. Mỗi hàm của store tương ứng một lời gọi dưới đây. Đây là ĐỀ XUẤT, chưa đối chiếu với controller thật của ERP; cần rà với các module `lich-pt`, `lop-nhom`, hội viên trước khi làm.

> **Đã làm trên ERP (nguồn đúng: `UngDungController`, tiền tố `/api/v1/ung-dung`, chỉ GET/POST):** đăng nhập thử; hội viên xem gói, đặt/đổi/huỷ PT; HLV xem lịch, xác nhận/hoàn thành/vắng/huỷ (`/hlv/pt/{id}/…`), đặt hộ (`/hlv/goi`, `/hlv/khung-trong`, `/hlv/pt`), giờ bận (`/hlv/ban`, `/hlv/ban/{id}/huy`); lớp nhóm từng buổi (`/lop`, `/lop/{id}/dang-ky|huy`, `/hlv/lop`, `/hlv/lop/{id}` + `/hoi-vien|them|bo/{dangKyId}`). Hội viên xác nhận đã tập buổi PT đã hoàn thành, chấm sao tuỳ chọn: `POST /pt/{id}/confirm-attendance` `{sessionRating?, coachRating?, comment?}` (1–5 sao, góp ý ≤ 1000 ký tự, chỉ một lần; buổi có `canConfirm`, đã xác nhận thì có `customerConfirmedAt`). Chưa làm: đăng nhập Zalo. Phần dưới là đề xuất ban đầu.

## 1. Đăng nhập Zalo (bắt buộc làm ở máy chủ)

Mini App chỉ lấy được `accessToken` và `phoneToken` từ `zmp-sdk`. Số điện thoại thật chỉ lấy được khi máy chủ đổi token với Zalo bằng secret key của ứng dụng, nên KHÔNG khớp được hội viên ở phía client.

1. Client gọi `authorize` (quyền `scope.userInfo`, `scope.userPhonenumber`), `getAccessToken`, `getPhoneNumber`.
2. Client gửi `POST /api/ung-dung/dang-nhap { accessToken, phoneToken }`.
3. Máy chủ gọi Zalo Open API (header `secret_key`) để đổi lấy số điện thoại, chuẩn hoá về 0xxxxxxxxx.
4. Khớp số với `hoi_vien` hoặc nhân viên HLV. Không khớp thì trả mã `CHUA_CO_TAI_KHOAN` kèm hướng dẫn liên hệ CLB (không tự tạo hội viên).
5. Trả JWT riêng của ứng dụng + `role` (`member` | `trainer`) + hồ sơ ngắn. Secret key chỉ nằm trong biến môi trường máy chủ.

## 2. Hội viên

| Hàm store | API đề xuất |
|---|---|
| tải dữ liệu nền | `GET /api/ung-dung/me` (hồ sơ, gói PT còn hiệu lực, quyền lợi lớp nhóm, chính sách) |
| genSlots | `GET /api/ung-dung/pt/khung-trong?hlv=&ngay=&phut=` — máy chủ tính, là nguồn đúng duy nhất |
| bookPt | `POST /api/ung-dung/pt` `{goiId, batDau, phut, ghiChu}` |
| reschedulePt | `PATCH /api/ung-dung/pt/{id}` `{batDau}` |
| cancelPt | `POST /api/ung-dung/pt/{id}/huy` → `{biTru: boolean}` |
| lớp nhóm | `GET /api/ung-dung/lop?tu=&den=&clb=`, `POST /lop/{id}/dang-ky`, `DELETE /lop/{id}/dang-ky` |

## 3. HLV

| Hàm store | API đề xuất |
|---|---|
| lịch của HLV | `GET /api/ung-dung/hlv/lich?tu=&den=` |
| đặt hộ hội viên | `POST /api/ung-dung/hlv/pt` `{hoiVienId, goiId, batDau, phut}` (xác nhận luôn) |
| confirmPt | `POST /hlv/pt/{id}/xac-nhan` |
| completePt | `POST /hlv/pt/{id}/hoan-thanh` (chỉ khi đã check-in) |
| noShowPt | `POST /hlv/pt/{id}/vang` |
| cancelPt | `POST /hlv/pt/{id}/huy` (không trừ buổi hội viên) |
| mở lớp | `POST /hlv/lop`, `POST /hlv/lop/{id}/huy`, `POST/DELETE /hlv/lop/{id}/hoi-vien/{hvId}` |
| lịch bận | `GET/POST /hlv/lich-ban`, `DELETE /hlv/lich-ban/{id}` |

`simulateCheckIn` chỉ có ở bản thử. Trong sản phẩm thật, check-in do máy chấm khuôn mặt ghi nhận (đã có luồng face-bridge).

## 4. Quy tắc phải do máy chủ kiểm lại (client chỉ gợi ý)

- Kiểm trùng lịch HLV, trùng lịch hội viên, lịch bận, ca làm, giờ mở cửa CLB, và trùng phòng khi mở lớp, trong cùng một giao dịch có khoá (tránh hai người đặt cùng một khung).
- Số buổi còn lại của gói = tổng − đã dùng − đã đặt chưa huỷ.
- Hạn huỷ/đổi miễn phí, đặt trước tối thiểu, mở check-in, hạn ghi vắng lấy từ cấu hình ERP (hiện là `Policy` trong seed).
- Mọi API lọc theo hội viên/HLV trong token; không nhận `memberId` từ client ở nhóm API hội viên.

## 5. Điểm cần Business chốt (đang là GIẢ ĐỊNH trong bản thử)

1. Hội viên chỉ huỷ đăng ký lớp được trước giờ học 2 giờ (`CLASS_CANCEL_MIN`).
2. Buổi PT do HLV đặt hộ được xác nhận luôn; do hội viên tự đặt thì chờ HLV xác nhận.
3. Huỷ buổi đang chờ xác nhận luôn miễn phí; HLV huỷ thì không trừ buổi hội viên.
4. Hội viên có nhiều gói thì tự chọn gói; HLV theo gói đã mua.
5. Hội viên không có quyền lợi lớp nhóm thì không đăng ký được lớp.
6. Thông báo: Zalo OA / ZNS cho nhắc lịch và xác nhận cần OA và mẫu tin được duyệt, chưa làm.
