# A One — Zalo Mini App (giao diện + dữ liệu mẫu)

Đặt lịch PT và lớp nhóm cho hội viên; HLV đặt hộ, xác nhận, mở lớp, báo giờ bận.

## Chạy thử trên trình duyệt (không cần Zalo)
```
npm install
npm run dev -- --config vite.preview.config.ts   # hoặc: npm run build:preview, mở dist-preview/index.html
```
Mở `index.html?as=member` hoặc `?as=trainer` để vào thẳng tài khoản mẫu.

## Chạy nối API thật (bản test)
```
npm install
npm run dev:api        # mở http://localhost:5173
```
Gọi `https://test.vfl.vn/api/v1/ung-dung` qua proxy của Vite (đổi đích bằng biến `AONE_API`). Đăng nhập bằng số điện thoại và mã đăng nhập thử đặt trên máy chủ; **không ghi mã vào repo**. Mới có lịch PT: hội viên đặt / đổi / huỷ, HLV xem lịch, xác nhận, hoàn thành, ghi vắng, huỷ, đặt hộ hội viên mình phụ trách, báo giờ bận. Chưa chạy được trong Zalo.

## Chạy trong Zalo
1. Cài `zmp-cli`, tạo Mini App trên Zalo Developers lấy App ID, rồi `zmp login` và `zmp init` trong thư mục này (sẽ sinh `zmp-cli.json`).
2. `npm run dev` (zmp start) để thử bằng Zalo Mini App Simulator hoặc Zalo thật; `zmp deploy` để đăng.
3. Đăng nhập thật cần backend đổi token lấy số điện thoại: xem `docs/API_UNG_DUNG.md`.

## Cấu trúc
- `src/lib/rules.ts` luật đặt lịch (thuần, có test), `src/store.tsx` thao tác, `src/screens/*` màn hình, `src/lib/seed.ts` dữ liệu mẫu.
- Đã kiểm: typecheck, 13 test luật, chạy thử luồng đặt PT trên Chrome. CHƯA thử trong Zalo thật (`app-config.json` viết tay, cần `zmp` xác nhận).
