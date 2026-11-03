# Hướng dẫn chạy thử check-in khuôn mặt trên màn Check-in của ERP

Ba phần chạy cùng lúc trên **cùng một máy** (máy quầy hoặc máy dev):

| Phần | Cổng | Làm gì |
|---|---|---|
| Backend Spring (`backend/`) | 8080 | Danh sách hội viên; ghi lượt vào cửa như khi quét QR |
| Dịch vụ nhận diện (`poc/face-checkin/`) | 8100 | Tìm mặt, so vector, trả về "đây là khách nào" |
| Frontend Next (`frontend/`) | 3000 | Màn Check-in: mở webcam, gửi khung hình, hiện kết quả |

Trình duyệt gọi thẳng dịch vụ nhận diện, không qua backend. Dịch vụ không có đăng nhập và chỉ nghe
`127.0.0.1`, nên chỉ dùng để chạy thử, không mở ra mạng.

## 1. Chuẩn bị (làm một lần)

Cần Python 3.12, Node, Docker Desktop và một webcam.

**Dịch vụ nhận diện** — tạo môi trường Python và tải 3 mô hình (khoảng 39 MB, có kiểm SHA-256):

```bat
cd poc\face-checkin
python -m venv .venv
.venv\Scripts\python.exe -m pip install -r requirements.txt
.venv\Scripts\python.exe tai_mo_hinh.py
```

**Frontend** — thêm dòng sau vào `frontend/.env.local` (tạo file nếu chưa có; file này không commit):

```
NEXT_PUBLIC_FACE_URL=http://localhost:8100
```

Không có dòng này thì màn Check-in giữ nguyên như cũ, không có phần khuôn mặt.

## 2. Mỗi lần chạy

1. **Docker Desktop**: bật `crm-local-db` (cổng 55433) và `redis`.
2. **Backend**: chạy như mọi khi (IntelliJ, hoặc `backend\mvnw.cmd spring-boot:run`). Nếu dừng ngay lúc
   khởi động thì xem mục "Gỡ lỗi" bên dưới.
3. **Dịch vụ nhận diện**: chạy `poc\face-checkin\chay.cmd`. Mở http://localhost:8100/api/trang-thai,
   thấy `{"soHoiVien": ...}` là được.
4. **Frontend**: `cd frontend` rồi `npm run dev`. Nếu frontend đang chạy từ trước khi thêm
   `NEXT_PUBLIC_FACE_URL` thì phải tắt và chạy lại.
5. Mở http://localhost:3000/check-in bằng **Chrome hoặc Edge**, đăng nhập, chọn **một CLB cụ thể** ở
   thanh trên (không chọn "Tất cả CLB"). Khung **Nhận diện khuôn mặt (chạy thử)** nằm dưới ô tìm khách.

Lần đầu bật camera, trình duyệt hỏi quyền camera: chọn **Cho phép**. Webcam chỉ dùng được trên
`localhost` hoặc `https`.

### Dùng trên test.vfl.vn / erp.vfl.vn (từ 03/11)

Khung **Nhận diện khuôn mặt (chạy thử)** luôn hiện trên màn Check-in. Nếu máy đang mở trang chưa chạy
dịch vụ, khung sẽ báo "Máy này chưa chạy dịch vụ nhận diện" và các nút bị khoá.

1. Trên máy quầy, cài dịch vụ như mục 1 (chỉ phần **Dịch vụ nhận diện**; không cần backend hay
   frontend local) rồi chạy `chay.cmd`.
2. Mở https://test.vfl.vn/check-in bằng Chrome hoặc Edge, chọn một CLB cụ thể, rồi bấm **Thử lại** trên
   khung.
3. Nếu trình duyệt hỏi quyền truy cập thiết bị trong mạng cục bộ, chọn **Cho phép**.

Lượt vào cửa được ghi vào hệ thống đang mở (test hoặc chính thức). Dữ liệu khuôn mặt nằm trên chính
máy quầy (`poc/face-checkin/data/kho.db`), không lên server.

## 3. Kịch bản test

Lượt vào cửa và số buổi bị trừ là **thật** trên DB đang chạy — nên dùng khách thử.

| # | Làm gì | Kết quả đúng |
|---|---|---|
| 1 | **Đăng ký khuôn mặt** → chọn một hội viên trong danh sách (gõ để lọc theo tên, SĐT, mã) → tích ô đồng ý → **Chụp 5 ảnh và đăng ký**, khách nhìn thẳng | "Đã đăng ký cho … (n ảnh đạt)", kèm số đo từng ảnh. Không có lượt vào cửa nào |
| 2 | Đóng hộp thoại → **Bật camera** → khách đó đứng nhìn camera 1–2 giây | "Đã nhận ra …", thông báo đã vào cửa, có lượt mới trong "Lượt hôm nay" |
| 3 | Khách vẫn đứng trước camera thêm vài giây | "… vừa check-in, không ghi thêm lượt" — không có lượt thứ hai |
| 4 | Một người **chưa đăng ký** đứng trước camera | "Chưa nhận ra…", không ghi lượt nào |
| 5 | Khách có gói hết hạn / sai CLB / đang tạm khoá | Backend từ chối với đúng lý do như khi quét QR |
| 6 | Giơ **ảnh của khách trên điện thoại** trước camera | Hiện tại sẽ **qua** (chống ảnh giả mới chỉ đo). Ghi lại để quyết định ngưỡng |
| 7 | Đăng ký mặt của khách A cho khách B | Bị chặn: "Khuôn mặt này đã đăng ký cho A" |
| 8 | Mở lại hội viên đã đăng ký → **Xoá dữ liệu** | Khách đó không còn được nhận ra |

Ghi lại cho mỗi lần thử: đúng / sai người / không nhận ra, mất bao lâu, ánh sáng, có đeo kính hay khẩu
trang không. Muốn xem điểm số chi tiết (điểm khớp, điểm thật/giả, hướng đầu) thì mở trang kiosk của
POC ở http://localhost:8100 → tab **Số đo**; trang này dùng chung dữ liệu với màn Check-in.

## 4. Chỉnh ngưỡng

Đặt biến môi trường **trước khi** chạy `chay.cmd`, ví dụ trong cùng cửa sổ cmd:

```bat
set NGUONG_KHOP=0.48
poc\face-checkin\chay.cmd
```

| Biến | Mặc định | Ý nghĩa |
|---|---|---|
| `NGUONG_KHOP` | 0.42 | Điểm giống tối thiểu để nhận là một người. Cao hơn: ít nhận nhầm, nhiều "chưa nhận ra" hơn. Đo trên dữ liệu mở cho thấy 0.48 an toàn hơn khi CLB đông |
| `BIEN_CACH` | 0.06 | Người giống nhất phải hơn người thứ hai bao nhiêu |
| `NGUONG_THAT` | (tắt) | Bật chặn ảnh giả. Chỉ đặt sau khi đo điểm người thật và ảnh điện thoại trên đúng camera này |
| `GIU_YEN_GIAY` | 1.0 | Phải nhìn bao lâu mới tính |
| `CHO_CHECK_IN_LAI_GIAY` | 60 | Nhận ra lại cùng người trong khoảng này thì không ghi thêm lượt |
| `CORS_ORIGINS` | `http://localhost:3000,http://localhost:3010,https://test.vfl.vn,https://erp.vfl.vn` | Địa chỉ frontend được gọi dịch vụ |

Toàn bộ ngưỡng và giải thích nằm ở `app/cau_hinh.py`.

## 5. Gỡ lỗi

| Hiện tượng | Nguyên nhân | Cách xử lý |
|---|---|---|
| Màn Check-in không có khung khuôn mặt | Thiếu `NEXT_PUBLIC_FACE_URL`, hoặc frontend chưa chạy lại | Thêm vào `frontend/.env.local`, tắt và chạy lại frontend |
| "Không nối được dịch vụ nhận diện" | `chay.cmd` chưa chạy, hoặc frontend chạy ở cổng không có trong `CORS_ORIGINS` | Chạy `chay.cmd`; cổng khác thì đặt `CORS_ORIGINS` |
| "Chưa cho phép dùng camera" | Trình duyệt chặn camera | Bấm biểu tượng ổ khoá trên thanh địa chỉ → Camera → Cho phép, tải lại trang |
| "Không mở được camera" | Ứng dụng khác (Zoom, Teams, trang kiosk 8100…) đang giữ webcam | Đóng ứng dụng đó |
| Đăng ký báo "chưa nhìn thẳng" / "mặt quá nhỏ" | Khách nghiêng đầu hoặc đứng xa | Nhìn thẳng, mặt chiếm khoảng 1/3 khung hình |
| "Nhận ra … nhưng dữ liệu này chưa gắn với khách ERP" | Khuôn mặt đăng ký từ tab Đăng ký của trang kiosk 8100 | Xoá ở trang kiosk, đăng ký lại từ màn Check-in |
| Danh sách hội viên báo lỗi quyền | Tài khoản thiếu `MEMBER_VIEW` | Cấp quyền cho vai trò, hoặc dùng tài khoản quản lý |
| Backend dừng: `missing column …` hoặc "Database đang ở Vxx nhưng code cần Vyy" | DB local cũ hơn code | Migrate DB (lệnh bên dưới). Nếu code thật ra không có Vyy: `backend\mvnw.cmd clean compile` hoặc IntelliJ **Build → Rebuild Project** (thư mục `target` còn file của nhánh khác) |

Migrate DB local bằng Flyway trong Docker — **backup trước**, vì `crm_local` chứa dữ liệu thật:

```bat
docker exec crm-local-db psql -U crm_local -d postgres -c "create database crm_local_bk_<ngay> template crm_local"
docker run --rm -v "%CD%\backend\src\main\resources\db\migration:/flyway/sql:ro" flyway/flyway:10 ^
  -url=jdbc:postgresql://host.docker.internal:55433/crm_local -user=crm_local -password=<mật khẩu DB> ^
  -locations=filesystem:/flyway/sql -baselineOnMigrate=true -baselineVersion=0 migrate
```

Chạy từ thư mục gốc `VFLManagement`, khi backend đang tắt. Không dùng `crm\tools\local_db.ps1 up` cho DB
này: lệnh đó còn chạy script tạo tài khoản admin.

## 6. Dữ liệu khuôn mặt

- Chỉ lưu **vector số** trong `poc/face-checkin/data/kho.db` (SQLite) cùng thời điểm khách đồng ý;
  không lưu ảnh. Thư mục `data/` không bao giờ được commit.
- Xoá một khách: nút **Xoá dữ liệu** trong hộp thoại đăng ký. Xoá hết: tắt `chay.cmd` rồi xoá file `kho.db`.
- Đây là dữ liệu sinh trắc học (dữ liệu cá nhân nhạy cảm theo Luật BVDLCN 91/2025): chỉ đăng ký cho
  người đã đồng ý, và xoá khi kết thúc đợt thử.
