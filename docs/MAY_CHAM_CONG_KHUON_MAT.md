# Máy chấm công khuôn mặt (Dahahi DAH1017) → VFL CRM

Áp dụng từ V60 (16/11/2026). Nguồn thiết kế: `faceDetech/HANDOFF-DAH1017-VFL-CRM.md` (ngoài repo).

## Luồng

```
DAH1017 ──MQTT──▶ face-bridge (PC trong LAN CLB) ──HTTPS + HMAC──▶ Caddy ──▶ backend:8080
                                                   POST /api/v1/tich-hop/thiet-bi-khuon-mat/su-kien
```

1. Backend kiểm chữ ký `X-Signature: sha256=<hex>` (HMAC-SHA256 của thân, khoá `CRM_FACE_WEBHOOK_SECRET`).
2. Tra máy theo S/N (hàm `crm_face_device_by_sn`) → tenant, CLB, tài khoản hệ thống của máy.
3. Ghi **mọi** sự kiện vào nhật ký `face_device_events` (chống trùng theo máy + RecordID + giờ máy).
4. Ghép người trên máy (`personId`) với khách / nhân viên: bảng `face_device_persons`; chưa có thì tự khớp
   `customId` trên máy với mã khách / mã hội viên / mã nhân viên.
5. Hội viên → luật vào cửa của check-in quầy (`CheckInQuayService.vaoCua`), người ghi lượt là tài khoản máy,
   `access_attempts.device_code = 'DAH1017:<sn>'`. Nhân viên → `employee_attendance` (`source = 'face_device'`):
   lần nhận diện đầu trong ngày (giờ CLB) là giờ vào, lần muộn nhất là giờ ra. Bảng lương đếm ngày công từ đây.

**Cửa do máy mở**, CRM chỉ ghi nhận. Kết quả "Từ chối — cửa đã mở" nghĩa là người đó đã vào dù gói không hợp lệ —
lễ tân CLB nhận thông báo.

### Trạng thái trong nhật ký

| Trạng thái | Ý nghĩa | Việc cần làm |
|---|---|---|
| Đã ghi nhận | Đã ghi lượt vào cửa / phiên chấm công | — |
| Từ chối — cửa đã mở | CRM từ chối (gói hết hạn, sai CLB…) | Mời khách ra quầy |
| Trùng lượt | Đã vào trong 30 phút (CHK-05) | — |
| Chưa ghép người | Người trên máy chưa gắn với ai | Tab "Người trên máy" → Ghép |
| Gửi bù — chờ duyệt | Vào cửa đến trễ hơn ngưỡng (máy gửi bù) | Quản lý xác minh → "Xác minh & ghi lượt" |
| Lỗi | Tài khoản máy bị khoá / thiếu quyền, nhân viên đang có phiên mở từ nguồn khác | Sửa rồi "Xử lý lại" |
| Bỏ qua | Người lạ, máy không xác thực, dưới ngưỡng, sai mục đích máy | — |

Mọi kết quả nghiệp vụ trả **200** cho bridge (bridge gửi tuần tự, non-2xx làm kẹt hàng đợi). Chỉ lỗi DB / tạm thời
trả 503; lỗi không lường trước lặp lại 5 lần thì ghi "Lỗi" và đi tiếp.

## Cài đặt

1. **Migration V60 + V61 + V62** (production: `tools/prod_migrate.ps1`), rồi cấp quyền:
   `psql "<kết nối>" -v ON_ERROR_STOP=1 -f backend/tools/v60_cap_quyen.sql`
   (FACE_DEVICE_MANAGE + FACE_PERSON_MAP cho ADMIN/DIRECTOR/MANAGER; FACE_PERSON_MAP cho vai trò check-in).
2. **Khoá webhook**: `openssl rand -hex 32` → `CRM_FACE_WEBHOOK_SECRET` trong `/opt/vfl/.env` (và bản test),
   `docker compose up -d backend`. Trống = backend trả 401 cho mọi webhook.
3. **Caddy** (sửa thẳng trên VPS, CI không ghi đè): thêm khối `handle /api/v1/tich-hop/*` như `deploy/Caddyfile`
   / `deploy/test/test.caddy`, rồi `docker compose exec caddy caddy reload --config /etc/caddy/Caddyfile`.
   Bản test: `vfl-test-backend` nay nằm cả mạng `production` để Caddy gọi được.
4. **Khai báo máy** ở màn *Máy chấm công khuôn mặt* → tab Thiết bị → Thêm máy (chọn CLB ở thanh trên): S/N
   `2568049`, mục đích. CRM tự tạo tài khoản `thietbi.2568049` (mật khẩu ngẫu nhiên, không đăng nhập được) với vai
   trò `THIET_BI` (chỉ CHECKIN_PERFORM) tại CLB đó. Khoá tài khoản này ở màn Tài khoản = máy ngừng ghi.
5. **Bridge** (`face-bridge/.env` trên PC CLB):
   ```
   WEBHOOK_URL=https://test.vfl.vn/api/v1/tich-hop/thiet-bi-khuon-mat/su-kien
   WEBHOOK_SECRET=<cùng giá trị CRM_FACE_WEBHOOK_SECRET>
   ```
   rồi `docker compose up -d`. Chỉ sự kiện MỚI sau khi bật mới được đẩy.
6. **Ghép người**: đăng ký khuôn mặt từ CRM (mục dưới) là đủ — customId tự đặt bằng mã CRM. Người đăng ký sẵn trên
   máy / Timesoft: đặt `customId` = mã khách (hoặc mã hội viên / mã nhân viên) → CRM tự ghép; chưa có mã → tab
   "Người trên máy" → Ghép. Ghép xong, sự kiện chưa ghép 35 ngày gần nhất của người đó được xử lý
   lại (vào cửa cũ thành "Gửi bù — chờ duyệt", chấm công ghi theo giờ máy).

## Đăng ký khuôn mặt một lần (V61 + V62)

Menu **Check-in ▾ Tại quầy / Máy khuôn mặt**. Đăng ký ở màn quầy (nút *Đăng ký khuôn mặt*) hay ở *Máy khuôn mặt →
Hồ sơ khuôn mặt* đều dùng CHUNG một form: chụp 5 ảnh (hoặc chọn 1–5 ảnh), bấm chọn ảnh gửi máy cửa, tích **đồng ý**
(bắt buộc — ảnh khuôn mặt là dữ liệu sinh trắc, dữ liệu cá nhân nhạy cảm), chọn nơi nhận → *Lưu và gửi*.

```
                      ┌─ face_device_commands ◀── POST …/lenh/lay (HMAC, mỗi 5 s) ── face-bridge (LAN) ── MQTT ─▶ máy cửa
form ─▶ CRM: hồ sơ ───┤   (một lệnh / máy)       ──▶ POST …/lenh/ket-qua (done / failed)
        (ảnh + đồng ý)└─ (trình duyệt) ─▶ /api/khuon-mat/dang-ky ─▶ dịch vụ webcam quầy (POC, FACE_URL)
```

- **CRM là nguồn gốc**: `face_profiles` (một dòng / khách hoặc nhân viên, ai ghi đồng ý, lúc nào) + `face_profile_photos`.
  Lưu CRM trước, rồi mới tới webcam quầy; form báo kết quả từng nơi. customId trên máy = mã khách / mã nhân viên.
- **Máy cửa**: `EditPerson` kèm ảnh chính, upsert theo customId (đăng ký lại = thay ảnh). Tạo mới máy trả
  `personId "0"` → bridge hỏi `SearchPerson` lấy personId thật; CRM ghép sẵn (`matched_by = crm_register`). Không
  thấy mặt → mã **464** → "Thất bại", chụp lại.
- **Webcam quầy** (chỉ khi môi trường đặt `FACE_URL`, chỉ cho khách): cần ≥ 3 ảnh đạt; POC chỉ giữ vector.
- **Rút đồng ý** (nút trong form): xoá ảnh trong CRM, huỷ lệnh đang chờ, mỗi máy đã có người này nhận `DelPerson`
  (firmware FaceGate/4.0.0 KHÔNG hỗ trợ `DeletePerson` — trả 409; `DelPerson` theo customId xoá được, đã thử
  16/11/2026), xoá ghép người trên máy, xoá khỏi webcam quầy. Máy báo "can't find" = coi như đã xoá.
- **Máy mới / máy vừa reset**: tab Thiết bị → *Đẩy hồ sơ* — gửi lại mọi hồ sơ đã có trên máy KHÁC cùng CLB (không
  tự mở cửa CLB khác cho hội viên). Cần FACE_DEVICE_MANAGE.
- Quyền đăng ký: FACE_PERSON_MAP (hoặc FACE_DEVICE_MANAGE) tại CLB của từng máy được chọn.
- Ảnh: frontend thu về JPEG ≤ 640 px; backend nhận JPEG ≤ 400 KB, cạnh ngắn ≥ 200 px. Lệnh bridge đã lấy mà quá
  2 phút chưa báo kết quả được trả lại; sau 3 lần → `failed / timeout`. Tên ghi lên máy bỏ dấu, ≤ 32 ký tự.
- Người đăng ký từ V61 (trước khi có hồ sơ) không có hồ sơ: đăng ký lại một lần để có ảnh + đồng ý trong CRM.
- **Chụp bằng máy cửa** (lệnh `capture_face`): máy Dahahi không có lệnh chụp từ xa, nên bridge lấy ảnh máy **tự
  chụp** khi thấy gương mặt lạ (`StrSnapPush`, mặt cắt sẵn 120×160) — hoặc lượt nhận diện (`RecPush`) của chính người
  đó nếu đã có trên máy — đến trong `CAPTURE_SECONDS` (60 s), tính cả ảnh tới trước lệnh tối đa 10 s, rồi `EditPerson`
  bằng ảnh đó. Máy không nhận ảnh (464) thì thử ảnh kế tiếp. Ảnh gửi về CRM thành ảnh hồ sơ (ảnh do máy chụp chỉ cần
  cạnh ngắn ≥ 100 px). Cần bật *MQTT → Người lạ: Tải lên* trên web máy, và chỉ để **một người** đứng trước máy: ai
  đi ngang trong lúc chờ có thể bị lấy nhầm ảnh. Đã thử trên máy thật 06/12/2026: ảnh về sau ~1 s, đăng ký được,
  nhận diện lại 95%.

## Chạy trên VPS — máy chấm công vẫn nhận lệnh?

> Phương án khác — máy chấm công nối THẲNG vào máy chủ CRM (không cần PC trong CLB, nhưng MQTT không mã hoá):
> [face-bridge/docs/CHAY_TREN_SERVER.md](../face-bridge/docs/CHAY_TREN_SERVER.md). Mã nguồn bridge nay ở `face-bridge/`.

Có. CRM không bao giờ gọi vào LAN; **bridge trong CLB chủ động gọi ra** VPS bằng HTTPS (đẩy sự kiện, hỏi lệnh, báo
kết quả), nên không cần mở cổng / NAT / IP tĩnh phía CLB. Điều kiện:

1. VPS: migration V60–V62, `CRM_FACE_WEBHOOK_SECRET`, khối Caddy `handle /api/v1/tich-hop/*` (sửa tay trên VPS).
2. PC bridge trong LAN CLB chạy liên tục (Docker `face-mosquitto` + `face-bridge`), ra được internet cổng 443.
   `.env`: `WEBHOOK_URL=https://<domain>/api/v1/tich-hop/thiet-bi-khuon-mat/su-kien`, `WEBHOOK_SECRET` = khoá trên VPS
   (`COMMAND_URL` tự suy ra). PC cần IP LAN cố định vì máy chấm công trỏ MQTT vào IP đó.
3. Đồng hồ PC bridge đúng (lệch > 5 phút thì CRM từ chối lệnh lấy / kết quả — chống phát lại).
4. Mất mạng: lệnh nằm chờ trong CRM, sự kiện nằm trong outbox của bridge; có mạng lại thì tự chạy tiếp.
5. Webcam quầy: bản test có dịch vụ `vfl-test-face` (profile `face`); **docker-compose production chưa có** dịch vụ
   này → trên production form chỉ hiện máy cửa cho tới khi thêm dịch vụ + `FACE_URL`.

## Máy đã quét nhưng CRM không có dữ liệu — đối soát và gửi lại

Máy Dahahi giữ **toàn bộ** bản ghi nhận diện trong bộ nhớ (vài chục nghìn bản), kể cả bản đã gửi xong. Khi nghi
thiếu dữ liệu, cho máy gửi lại bản ghi của khoảng thời gian đó: bridge và CRM bỏ qua bản đã có, chỉ bản thiếu được
ghi thêm. Không cần nhập tay, không sinh trùng.

**Trước tiên xem nhật ký trong CRM** (Cài đặt › Máy khuôn mặt): nhiều lượt "mất" thực ra đã vào CRM nhưng đang
"Chưa ghép người", "Gửi bù — chờ duyệt" hoặc "Lỗi" — xử lý theo bảng trạng thái ở trên, không cần gửi lại.

**Gửi lại từ máy** (cần đứng trong LAN của máy, đăng nhập web máy bằng tài khoản quản trị):

1. Mở `http://<IP máy>/` → đăng nhập → **Nhật ký kiểm soát**. Cột *Trạng thái tải lên → MQTT* có dấu ✓ là máy
   đã gửi và đã được bridge xác nhận.
2. Khung bên phải **Ghi lại việc truyền lại**: tick **MQTT** (chỉ MQTT, không tick "Tất cả").
3. Hoặc tick chọn từng dòng trong bảng, hoặc tick **Truyền lại theo thời gian** rồi chọn giờ bắt đầu / kết thúc.
4. Bấm gửi → máy báo "Thành công" rồi gửi lần lượt khoảng 1 bản / giây (một ngày vài trăm lượt mất vài phút).
5. Kiểm tra: log bridge có dòng `Luu event …` cho bản mới, `Trung … -> chi ACK lai` cho bản đã có; nhật ký CRM có
   thêm các lượt còn thiếu.

Lưu ý:

- Lượt **vào cửa** gửi lại trễ hơn ngưỡng của máy (mặc định 10 phút) vào CRM ở trạng thái "Gửi bù — chờ duyệt",
  không tự trừ lượt; quản lý xác minh rồi ghi lượt. Lượt **chấm công** nhân viên được ghi theo giờ máy.
- Máy phải đang trỏ MQTT về đúng bridge của CRM; gửi lại khi máy trỏ nơi khác thì dữ liệu đi nơi đó.
- Chỉ đối soát được trên bridge đã có bản sửa chống trùng theo **RecordID + giờ máy** (12/2026). Bản cũ chống trùng
  chỉ theo RecordID: máy bị reset / xoá nhật ký thì RecordID đếm lại từ đầu, lượt mới trùng số với lượt cũ bị coi là
  trùng và bỏ mất (đây là nguyên nhân hay gặp của "máy đã quét nhưng CRM không có").
- Web máy cho đọc danh sách bản ghi qua `GET /webs/getControl?action=list&group=CONTROL&begintime=…&endtime=…&beginno=…&reqcount=…`
  (có RecordID `uid`, giờ `utime`, tên, trạng thái tải lên) và gửi lại qua
  `POST /webs/SetReupload?action=uploadPlat&group=CFGUPLOADPlLAT&RecordID=[…]&RecordType=2` (2 = MQTT) — dùng được
  nếu sau này cần công cụ so lệch tự động chạy trong LAN. Bản ghi trên máy không có mã người nên không nạp thẳng vào
  CRM được; luôn đi đường gửi lại qua MQTT.
- Đổi mật khẩu web máy khỏi mặc định của hãng: ai trong LAN cũng gọi được hai lệnh trên.

## Chưa làm

- Đặt hiệu lực thẻ trên máy theo hạn gói (máy hiện tự mở cửa cho người có trên máy, kể cả gói đã hết).
- CRM ra lệnh mở / chặn cửa (cần khảo sát bộ lệnh MQTT).
- Ảnh nhận diện trong nhật ký (bridge chưa gửi `image_base64`).
- Ca làm việc / làm tròn giờ / ca qua nửa đêm khi chấm công: phiên tính theo ngày lịch giờ CLB; ngày chỉ có
  một lần quét được đóng ở giờ vào + 1 giây kèm ghi chú "thiếu giờ ra" để quản lý bổ sung.
- Khoá webhook riêng từng máy (hiện một khoá chung).
