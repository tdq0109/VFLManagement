# POC — Check-in bằng khuôn mặt với webcam thường

Kiosk (tablet / PC + webcam) tại quầy: khách đứng nhìn camera 1–2 giây, không bấm gì → nhận ra hội
viên → (tuỳ chọn) gọi lệnh vào cửa của ERP. ERP vẫn quyết định cho vào hay không
(CHK-02..06); kiosk chỉ thay bước "lễ tân tìm khách".

**Đây là POC, không phải bản chạy thật** — xem mục "Chưa có / cần làm cho bản thật".

Chạy thử trên màn Check-in của ERP, từng bước và kịch bản test: xem [HUONG_DAN.md](HUONG_DAN.md).

## Chạy

```bat
cd poc\face-checkin
python -m venv .venv
.venv\Scripts\python.exe -m pip install -r requirements.txt
.venv\Scripts\python.exe tai_mo_hinh.py        &rem ~39 MB, kiểm SHA-256
chay.cmd                                         &rem http://localhost:8100
```

Mở **http://localhost:8100** bằng Chrome/Edge và cho phép camera (trình duyệt chỉ cấp webcam cho
`localhost` hoặc `https`). Tab **Đăng ký**: nhập mã, họ tên, tích ô đồng ý, chụp 5 ảnh. Tab
**Check-in**: tự quét, chỉ cần đứng nhìn camera. Tab **Số đo**: hiện hướng đầu, điểm thật/giả, điểm khớp, thời gian xử lý.

Kiểm thử (không cần webcam): `.venv\Scripts\python.exe -m unittest kiem_thu -v` — đặt `ANH_MAU`
trỏ tới thư mục chứa `lena.jpg`, `messi5.jpg` (ảnh mẫu OpenCV) để chạy cả phần mô hình.

### Nối ERP (tuỳ chọn)

```bat
set ERP_URL=http://localhost:8090
set ERP_LOCATION_ID=<id CLB>
set ERP_TOKEN=<JWT của một tài khoản lễ tân có CHECKIN_PERFORM>
chay.cmd
```

Khi đăng ký nhập "ID khách trong ERP". Nhận ra xong, POC gọi
`POST /api/v1/check-in/vao-cua {khachId, locationId, quyen: null, idempotencyKey}` — đúng lệnh nút
"Cho vào" ở quầy — và hiện kết quả ERP (`cho-vao` / `tu-choi` + lý do, số lượt còn lại).

### Ghép vào màn Check-in của ERP

Cách này không cần `ERP_URL` / `ERP_TOKEN`: dịch vụ chỉ trả lời "đây là khách nào", màn check-in
ghi lượt bằng phiên của lễ tân như khi quét QR.

1. Chạy dịch vụ này (`chay.cmd`, cổng 8100). Mặc định nhận CORS từ `http://localhost:3000`,
   `http://localhost:3010`, `https://test.vfl.vn` và `https://erp.vfl.vn`; địa chỉ khác thì đặt `CORS_ORIGINS`.
2. Thêm `NEXT_PUBLIC_FACE_URL=http://localhost:8100` vào `frontend/.env.local`, rồi chạy lại frontend.
   Không đặt biến này thì màn check-in giữ nguyên như cũ.
3. Mở màn Check-in, chọn một CLB cụ thể. **Đăng ký khuôn mặt**: chọn hội viên trong danh sách (gõ
   để lọc), tích đồng ý, chụp 5 ảnh; bước này không ghi lượt. **Bật camera**: khách nhìn 1–2 giây, nhận ra là tự ghi lượt.

Dữ liệu đăng ký ở tab Đăng ký của kiosk không gắn id khách ERP thì không ghi lượt được; đăng ký lại từ
màn Check-in. Không nhận ra thì không ghi lượt từ chối, để người đi ngang qua không thành một lượt.

## Mô hình — chỉ loại được dùng thương mại

| Việc | Mô hình | License | Kích thước |
|---|---|---|---|
| Tìm mặt + 5 điểm mốc | YuNet 2023mar (OpenCV Zoo) | MIT | 0,2 MB |
| Vector khuôn mặt 128 chiều | SFace 2021dec (OpenCV Zoo) | Apache 2.0 | 39 MB |
| Chống ảnh giả (thụ động) | MiniFAS INT8 (facenox/face-antispoof-onnx, gốc Minivision Silent-Face) | Apache 2.0 | 0,6 MB |

Không dùng `buffalo_l` / `antelopev2` của InsightFace (trọng số chỉ cho nghiên cứu) và không dùng
mô hình đi kèm CompreFace (gốc InsightFace, chưa rõ quyền thương mại). Muốn chính xác hơn SFace:
thay bằng AuraFace v1 (Apache 2.0, ResNet100, 260 MB, chạy qua onnxruntime) — vector 512 chiều thay vì 128, nên phải đăng ký lại toàn bộ.

## Cách chạy một lượt check-in

```
nhin-thang ──nhìn thẳng đủ 1 giây (≥3 khung) → so 1:N với cả kho──▶ xong → (gọi ERP)
```

Máy trạng thái chạy ở **server** (`app/phien.py`); kiosk chỉ gửi khung JPEG khoảng 5 lần/giây và hiện
thông điệp. Mỗi khung CPU mất ~25–50 ms (đo trên máy dev).

**Rủi ro của luồng này: mặc định, ảnh hội viên giơ trên điện thoại vẫn check-in được.**
Chỉ nhìn 1–2 giây thì không còn thử thách chủ động nào; lớp duy nhất có thể chặn là MiniFAS, mà lớp
này chưa bật được khi chưa đo trên camera của CLB. Xem `NGUONG_THAT` bên dưới.

Lớp chống gian lận:
- **MiniFAS mỗi khung** — mặc định **chỉ đo, không chặn**. Thử trên webcam laptop thật, người thật
  cũng bị chấm "giả" ở ngưỡng gốc: mô hình học trên CelebA-Spoof nên lệch theo loại camera. Muốn bật
  chặn: đo điểm người thật và ảnh giơ trên điện thoại trên đúng camera của CLB (tab Số đo, hoặc số
  đo từng ảnh khi đăng ký), rồi đặt `NGUONG_THAT` ở giữa hai nhóm; khi đó 3 khung dưới ngưỡng
  liên tiếp thì từ chối.
- **Thử thách quay đầu ngẫu nhiên** — mặc định **tắt** vì làm check-in chậm; đặt `THU_THACH_QUAY=1`
  để bật. Chặn được ảnh in, ảnh trên điện thoại; không chặn được video.
- **Nhìn đủ `GIU_YEN_GIAY` (1 giây)** — người đi ngang qua không bị tính lượt. Lệch tới `NHIN_CAMERA`
  (0,30) vẫn chấp nhận; lúc đăng ký chặt hơn (`NHIN_THANG` 0,22) để mẫu lưu tốt.
- **Không tính hai lượt**: nhận ra lại cùng hội viên trong `CHO_CHECK_IN_LAI_GIAY` (60 giây, tính từ
  lần cuối thấy) thì chỉ hiện lại kết quả cũ, không gọi ERP.
- **Mất mặt / mặt nhảy chỗ / người thứ hai chen vào** giữa chừng → làm lại từ đầu.
- **So 1:N có biên cách**: người giống nhất phải vượt `NGUONG_KHOP` (0,42) *và* bỏ xa người thứ
  hai `BIEN_CACH` (0,06) — hai người na ná nhau thì không nhận bừa, mời quét QR.
- **Đăng ký**: bắt buộc tích đồng ý; ≥3 ảnh đạt (nhìn thẳng, đủ to; thật — nếu đã bật `NGUONG_THAT`); các ảnh phải cùng một
  người; mặt đã đăng ký cho mã khác thì chặn (`NGUONG_TRUNG` 0,50).

Mọi ngưỡng nằm ở `app/cau_hinh.py`, đổi được bằng biến môi trường cùng tên.

## Đã kiểm

- 18 test: 15 test máy trạng thái (chỉ nhìn là xong, nhìn chưa đủ lâu, chưa có ai thì không hết giờ,
  lỡ khung / rời đi, hơi lệch vs quay hẳn, người lạ, ảnh giả khi bật ngưỡng, chế độ chỉ đo, luồng quay
  đầu khi bật, hai người, hết giờ, hai hội viên na ná…) + 3 test mô hình trên ảnh mẫu.
- Chạy trang kiosk thật với camera giả (ảnh mẫu Lena phát qua `captureStream`): không bấm gì, từ lúc
  có mặt tới "Xin chào" **1,4 giây**; còn đứng đó thì lượt sau hiện "không tính thêm lượt"; sang tab
  Đăng ký thì ngừng quét, quay lại thì quét tiếp. Ảnh tĩnh này qua được — đúng rủi ro nêu ở trên.
- Phần ghép vào màn Check-in, với camera giả và kho tạm: nhận ra sau 1,3 giây và báo id khách một lần;
  đứng tiếp không báo lại; đăng ký chặn mặt đã thuộc khách khác, đăng ký lại thì thay, xoá được; dịch vụ
  tắt thì báo cần chạy `chay.cmd`. Danh sách hội viên thử bằng dữ liệu giả (lọc, dòng chưa gắn khách bị khoá).
  **Chưa thử** ghi lượt vào cửa với backend thật.

**Chưa kiểm**: chạy với webcam và người thật (môi trường dev không có camera). Cần thử ở CLB:
ánh sáng quầy, ngược sáng cửa kính, khẩu trang, kính, nhiều người xếp hàng; và thử tấn công
bằng ảnh in, ảnh điện thoại, video. Lưu ý MiniFAS chỉ đúng với ảnh **chụp qua camera** — đưa
thẳng file ảnh số vào thì nó không phân biệt được (ảnh mẫu Lena ra "thật").

Chiều quay trái/phải (khi bật `THU_THACH_QUAY`) suy từ hình học (ảnh không lật gương: mũi lệch sang phải ảnh = khách quay
sang trái của họ). Nếu thử thật thấy ngược, đổi dấu ở `Phien.xu_ly`.

## Đo độ chính xác trên dữ liệu mở

`do_chinh_xac.py` chạy qua đúng `BoNhanDien` của kiosk, kết quả ghi vào `data/do-chinh-xac/ket-qua.json`.
Dữ liệu chỉ dùng đo nội bộ, để trong `data/` (không commit, không dùng huấn luyện). Đặt vào `data/do-chinh-xac/`:

- `lfw/pairs.txt` — https://ndownloader.figshare.com/files/5976006
- `lfw/lfw_funneled/` — giải nén https://ndownloader.figshare.com/files/5976015
- `viet/train.parquet` — `data/train-00000-of-00001-e97e83ad56524b9c.parquet` của `fptudsc/face-celeb-vietnamese` trên Hugging Face

Kết quả (đo 31/10/2026, ngưỡng 0,42, biên cách 0,06, mỗi lượt thử chỉ một ảnh):

| Phép đo | Nhận đúng | Nhận nhầm người | Không nhận ra | Người lạ lọt |
|---|---|---|---|---|
| Mô phỏng CLB trên LFW (200 hội viên) | 99,76% | 0,02% | 0,22% | 4,2% |
| Ảnh người Việt, đã gộp nhãn trùng (167) | 78,9% | 1,5% | 19,6% | 11,3% |
| Ảnh người Việt, chỉ ảnh nhìn thẳng (167) | 83,2% | 1,3% | 15,5% | 11,3% |

LFW 6.000 cặp đạt 99,13% ± 0,38; cắt sát mặt 160×160 đạt 98,63%. Khoảng cách giữa LFW và ảnh người Việt
**chưa tách được** do dữ liệu khó (ảnh chỉnh sửa, nhãn lấy từ web) hay do mô hình kém với nhóm mặt này.
Đây là ảnh báo chí, không thay được phép đo bằng webcam tại CLB.

## Chưa có / cần làm cho bản thật

1. **Quyết định phạm vi**: SRS v2.2 xếp check-in khuôn mặt vào Giai đoạn 2 — cần PO duyệt.
2. **Pháp lý** (Luật BVDLCN 91/2025 + NĐ 356/2025, hiệu lực 1/1/2026): dữ liệu sinh trắc là dữ
   liệu nhạy cảm → bản ghi đồng ý riêng loại `biometric` chứng minh được, đánh giá tác động,
   luôn có cách check-in không dùng mặt (QR / lễ tân), xoá vector khi rút đồng ý hoặc thôi hội viên.
3. **ERP**: tài khoản **thiết bị** theo CLB thay cho token lễ tân (`CheckInQuayService.vaoCua`
   hiện đòi người thao tác); bảng vector trong Postgres, mã hoá khi lưu; màn đăng ký khuôn mặt
   trong hồ sơ khách thay cho tab Đăng ký của POC; nhật ký nhận diện (điểm khớp, kết quả) để rà soát.
4. **Bảo mật POC**: API không đăng nhập, chỉ nghe `127.0.0.1`. Không mở ra mạng như hiện tại.
5. **Chính xác**: đo FAR/FRR trên ảnh thật của CLB rồi chỉnh `NGUONG_KHOP`; cân nhắc AuraFace.
