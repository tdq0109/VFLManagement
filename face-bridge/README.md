# Face bridge – nhận dữ liệu máy chấm công Dahahi thay cho Timesoft

> Hai cách chạy: **PC trong LAN CLB** (`docker-compose.yml`, mô tả dưới đây — bridge chỉ gọi RA CRM bằng HTTPS) hoặc
> **trên máy chủ CRM**, máy chấm công nối thẳng vào server (`docker-compose.server.yml` / profile `face-device` của
> `deploy/`) — xem [docs/CHAY_TREN_SERVER.md](docs/CHAY_TREN_SERVER.md).

Service chạy trên máy tính trong LAN, thay cloud Timesoft: nhận mọi dữ liệu máy chấm công
**Dahahi DAH 1017 (S/N 2568049)** đẩy lên qua MQTT, lưu lại và cung cấp cho hệ thống nội bộ
qua **REST API** và **webhook**. Phần nhận diện vẫn chạy trên máy; chỉ có đầu ra dữ liệu được
chuyển hướng.

```
 Máy chấm công ──MQTT:1883──▶ Mosquitto ──▶ face-bridge ──▶ SQLite (data/face_bridge.db)
 (192.168.1.183 Wi-Fi /        (Docker)       (Docker)   ├─▶ Ảnh JPEG (data/images/…)
  192.168.1.232 dây)              ▲               │       ├─▶ REST API :8080
                                  └──── ACK ──────┘       └─▶ Webhook → hệ thống nội bộ
```

## Mục lục
1. [Chạy service](#1-chạy-service)
2. [Cấu hình (.env)](#2-cấu-hình-env)
3. [API](#3-api)
4. [Webhook](#4-webhook)
5. [Schema dữ liệu](#5-schema-dữ-liệu)
6. [Giao thức MQTT của máy (khảo sát thực tế)](#6-giao-thức-mqtt-của-máy-khảo-sát-thực-tế)
7. [Vận hành và xử lý sự cố](#7-vận-hành-và-xử-lý-sự-cố)
8. [Rollback về Timesoft](#8-rollback-về-timesoft)
9. [Những gì chưa kiểm chứng](#9-những-gì-chưa-kiểm-chứng)

---

## 1. Chạy service

**Yêu cầu:** Windows + Docker Desktop (WSL2). Máy tính có IP LAN cố định
(hiện tại `192.168.1.144`, **nên đặt DHCP reservation trên router**, vì máy chấm công trỏ
cứng vào IP này).

```powershell
cd "D:\Work\VFL CRM\faceDetech\face-bridge"
copy .env.example .env            # lần đầu: điền MQTT_PASS, API_TOKEN...
docker compose up -d --build      # dựng broker + service
docker compose ps                 # cả 2 container phải "Up (healthy)"
curl http://localhost:8080/health
```

### Tạo user/password cho broker (lần đầu hoặc khi đổi mật khẩu)
Mật khẩu trong `.env` (`MQTT_PASS`) phải khớp với file `mosquitto/config/passwd`
**và** với mật khẩu đã nhập trên máy chấm công.

```bash
docker run --rm -v "$PWD/mosquitto/config:/mosquitto/config" eclipse-mosquitto:2.0.20 \
  mosquitto_passwd -b /mosquitto/config/passwd faceagent "<MQTT_PASS>"
docker compose restart mosquitto
```

### Mở firewall (một lần, cần quyền Administrator)
```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\open-firewall.ps1          # mở TCP 1883 cho 192.168.1.0/24
powershell -ExecutionPolicy Bypass -File .\scripts\open-firewall.ps1 -Remove  # gỡ
```
WSL đang ở chế độ `networkingMode=mirrored`, nên phải mở ở cả Windows Firewall lẫn Hyper-V
firewall. Trên Windows 11 bản mới, rule Windows được tự kế thừa sang Hyper-V và script đã xử lý
trường hợp này. Muốn máy khác trong LAN gọi API thì mở thêm cổng 8080 theo cách tương tự.

### Tự chạy khi máy tính khởi động
- Hai container đặt `restart: unless-stopped`: tự khởi động lại khi lỗi và khi Docker khởi động.
- **Cần bật:** Docker Desktop → *Settings → General →* ☑ **Start Docker Desktop when you sign in
  to your computer**. Docker Desktop chỉ chạy sau khi Windows đã đăng nhập, nên với máy chạy
  24/7 cần bật tự đăng nhập Windows (hoặc luôn để đăng nhập sẵn) và **tắt Sleep** trong Power settings.
- Khi máy tính tắt hoặc ngủ, máy chấm công **vẫn giữ bản ghi** và gửi bù khi broker lên lại
  (xem [mục 6](#6-giao-thức-mqtt-của-máy-khảo-sát-thực-tế)).

### Chạy test
```bash
docker compose run --rm --no-deps -v "$PWD/samples:/app/samples:ro" face-bridge \
  python -m unittest discover -s tests -v
```

### Cấu trúc thư mục
| Đường dẫn | Nội dung |
|---|---|
| `app/` | Service: `main.py` (API), `mqtt_worker.py` (nhận + ACK), `ingest.py` (parse/lưu), `workers.py` (cảnh báo, webhook), `db.py` (schema), `config.py`, `import_raw.py` |
| `mosquitto/config/` | `mosquitto.conf`, `passwd` |
| `data/face_bridge.db` | Database SQLite |
| `data/images/<sn>/<ngày>/` | Ảnh chụp lúc nhận diện (JPEG) |
| `data/mqtt-log/<ngày>.jsonl` | Log thô mọi message service nhận (đã bỏ ảnh), dùng để đối soát |
| `data/raw/` | Log của sniffer khảo sát (có ảnh đầy đủ) |
| `sniffer/` | `sniffer.py` (ghi message thô), `ack_probe.py` (công cụ đã dùng để dò định dạng ACK) |
| `samples/` | Mẫu payload thật (ảnh đã cắt bớt) |
| `docs/rollback-timesoft.md` | Cấu hình gốc của Timesoft và cách rollback |
| `scripts/open-firewall.ps1` | Mở/gỡ firewall cổng 1883 |

---

## 2. Cấu hình (.env)

Mọi cấu hình nằm trong `.env`, không viết cứng trong code. Mẫu: `.env.example`.
Khi chạy trong Docker, `docker-compose.yml` ghi đè `MQTT_HOST`, `DATABASE_URL`, `IMAGE_DIR`,
`RAW_LOG_DIR` cho đúng đường dẫn trong container.

| Biến | Mặc định | Ý nghĩa |
|---|---|---|
| `HOST_LAN_IP` | `192.168.1.144` | IP máy tính (máy chấm công trỏ vào đây). Chỉ để ghi nhớ |
| `DEVICE_IP`, `DEVICE_SN` | | Thông tin máy chấm công |
| `MQTT_HOST`, `MQTT_PORT` | `127.0.0.1`, `1883` | Broker |
| `MQTT_USER`, `MQTT_PASS` | | Tài khoản broker (giống tài khoản nhập trên máy chấm công) |
| `MQTT_TOPIC` | `mqtt/face/#` | Topic service subscribe |
| `MQTT_CLIENT_ID` | `face-bridge` | Client id (persistent session) |
| `DEVICE_TZ` | `+07:00` | Múi giờ của trường `time` máy gửi (máy gửi không kèm múi giờ) |
| `DATABASE_URL` | `sqlite:///data/face_bridge.db` | Đổi Postgres: `postgresql+psycopg://user:pass@host:5432/db` và bỏ comment `psycopg` trong `requirements.txt` |
| `IMAGE_DIR` | `data/images` | Thư mục ảnh |
| `IMAGE_FORMAT` | `jpeg` | `jpeg` = đổi BMP sang JPEG (nhỏ hơn khoảng 7 lần); `original` = giữ nguyên |
| `RAW_LOG_DIR` | `data/mqtt-log` | Log thô; để trống thì tắt |
| `API_PORT` | `8080` | Cổng API trên máy tính |
| `API_TOKEN` | | Nếu đặt thì mọi API (trừ `/health`) phải gửi header `X-API-Key` |
| `WEBHOOK_URL` | *(trống = tắt)* | URL nhận sự kiện của hệ thống nội bộ |
| `WEBHOOK_SECRET` | | Khóa ký HMAC-SHA256 cho webhook |
| `WEBHOOK_TIMEOUT` | `10` | Giây |
| `COMMAND_URL` | *(suy từ `WEBHOOK_URL`: `…/su-kien` → `…/lenh`)* | Nơi lấy lệnh từ CRM: đăng ký (`EditPerson` + ảnh) và xoá (`DelPerson` theo customId — firmware này không hỗ trợ `DeletePerson`). `off` = tắt |
| `COMMAND_POLL_SECONDS` | `5` | Chu kỳ hỏi lệnh mới |
| `COMMAND_GAP_SECONDS` | `2` | Khoảng cách giữa hai lệnh gửi máy (máy bỏ lệnh nếu gửi quá nhanh) |
| `COMMAND_ACK_TIMEOUT` | `20` | Giây chờ máy trả `<op>-Ack`; quá thì báo CRM `timeout` |
| `CAPTURE_SECONDS` | `60` | Lệnh *Chụp bằng máy cửa*: giây chờ máy gửi ảnh gương mặt lạ (`StrSnapPush`) để đăng ký |
| `OFFLINE_ALERT_SECONDS` | `180` | Cảnh báo khi máy im lặng quá số giây này |
| `MONITOR_INTERVAL` | `20` | Chu kỳ kiểm tra (giây) |
| `DEVICE_SEEN_SECONDS` | `300` | Gửi `device.online` theo heartbeat tối đa 1 lần / số giây này (`0` = tắt) |
| `SNIFF_TOPICS`, `SNIFF_AUTO_ACK` | `#`, `0` | Chỉ dùng cho sniffer. **Không bật `SNIFF_AUTO_ACK=1` khi service đang chạy** |

Đổi `.env` xong thì chạy `docker compose up -d` để áp dụng.

---

## 3. API

Tài liệu tương tác: **http://localhost:8080/docs**. Mọi endpoint (trừ `/health`) yêu cầu header
`X-API-Key: <API_TOKEN>`.

| Method | Đường dẫn | Mô tả |
|---|---|---|
| GET | `/health` | Tình trạng: kết nối MQTT, thống kê, số event, outbox đang chờ |
| GET | `/events` | Danh sách sự kiện (xem tham số bên dưới) |
| GET | `/events/{id}` | Chi tiết 1 sự kiện. `?raw=true` kèm payload gốc |
| GET | `/events/{id}/image` | Ảnh chụp lúc nhận diện (JPEG) |
| GET | `/devices/status` | Trạng thái các máy: `online` / `offline` / `lost` |
| GET | `/devices/{sn}/log` | Lịch sử online / offline / lost / recovered |
| GET | `/outbox?status=pending\|done` | Hàng đợi webhook (kiểm tra lỗi gửi) |

Tham số `GET /events`:
| Tham số | Ví dụ | Ghi chú |
|---|---|---|
| `date_from`, `date_to` | `2026-11-12` | Theo **ngày giờ máy**, bao gồm cả hai đầu |
| `person_id` | `711` | Khớp chính xác |
| `person` | `nguyen` | Tên, tìm gần đúng, không phân biệt hoa thường |
| `device_sn` | `2568049` | |
| `since_id` | `120` | Lấy event có `id > 120`, sắp xếp tăng dần, dùng để **poll như hàng đợi** |
| `limit`, `offset`, `order` | `100`, `0`, `desc` | `limit` tối đa 1000 |

```bash
curl -H "X-API-Key: $API_TOKEN" "http://localhost:8080/events?date_from=2026-11-12&person_id=711"
```
```json
{
  "total": 1, "count": 1, "last_id": 1,
  "items": [{
    "id": 1, "device_sn": "2568049", "event_type": "RecPush", "record_id": "21469",
    "person_id": "711", "person_name": "WIN_20261111_23_50_37_Pro",
    "custom_id": null, "id_card": null, "phone": null,
    "person_type": "0", "verify_status": "1", "similarity": 90.199997,
    "direction": "entr", "open_door_way": "0", "rfid_card": null,
    "event_time": "2026-11-12T00:16:57+07:00", "event_date": "2026-11-12",
    "is_resend": false, "image_url": "/events/1/image",
    "received_at": "2026-11-11T17:16:57.845077+00:00"
  }]
}
```

**Lấy dữ liệu theo kiểu poll (không dùng webhook):** hệ thống nội bộ lưu lại `last_id`, rồi định kỳ
gọi `GET /events?since_id=<last_id>&limit=500` và cập nhật `last_id` từ kết quả trả về.

---

## 4. Webhook

Khi đặt `WEBHOOK_URL`, service **POST JSON** cho từng sự kiện. Sự kiện được ghi vào bảng `outbox`
**trong cùng transaction** với bản ghi chấm công, nên không mất dù service khởi động lại hay hệ
thống nội bộ đang tắt. Service gửi **lần lượt theo thứ tự**; nếu lỗi (không phải HTTP 2xx hoặc
timeout) thì thử lại sau 5s, 10s, 20s… tối đa 1 giờ, và tạm dừng các sự kiện phía sau cho đến khi
gửi được. Phía nhận nên **idempotent theo `event.id`**, vì có thể nhận trùng nếu mạng lỗi đúng
lúc đã gửi xong.

Header: `Content-Type: application/json`, `X-Event-Kind`, `X-Outbox-Id`, và
`X-Signature: sha256=<hex>` (HMAC-SHA256 của body với `WEBHOOK_SECRET`, nếu có đặt).

| `type` | Khi nào | Nội dung |
|---|---|---|
| `attendance.recognized` | Mỗi bản ghi mới (kể cả gửi bù) | `{"type", "event": {… như API …}}` |
| `device.lost` | Máy im lặng > `OFFLINE_ALERT_SECONDS` | `{"type", "device_sn", "name", "ip", "silent_seconds", "last_seen_at"}` |
| `device.recovered` | Máy có tín hiệu lại sau khi đã cảnh báo | `{"type", "device_sn", "down_seconds", "at"}` |
| `device.online` | Máy báo Online; lần đầu thấy máy từ khi bridge khởi động; rồi theo heartbeat, tối đa 1 lần / `DEVICE_SEEN_SECONDS` | `{"type", "device_sn", "ip", "at"}` |

Kiểm tra chữ ký phía nhận (Python):
```python
import hmac, hashlib
expected = "sha256=" + hmac.new(SECRET.encode(), request_body_bytes, hashlib.sha256).hexdigest()
assert hmac.compare_digest(expected, request.headers["X-Signature"])
```
Ảnh không gửi kèm webhook. Bên nhận lấy ảnh qua `GET {base}{event.image_url}` với `X-API-Key`.

---

## 5. Schema dữ liệu

Dùng SQLAlchemy Core (`app/db.py`), bảng tự tạo khi khởi động. Mọi cột thời gian kiểu `DateTime`
đều là **UTC**; riêng `event_time_local` / `event_date` theo giờ máy.

**`events`**: mỗi bản ghi máy đẩy lên
| Cột | Kiểu | Nguồn (`info.*`) / ý nghĩa |
|---|---|---|
| `id` | int PK | Tự tăng; dùng cho `since_id` |
| `dedupe_key` | str UNIQUE | `<sn>:<operator>:<RecordID>:<time>` (RecordID đếm lại từ đầu khi máy reset nên phải kèm giờ máy; bản ghi cũ có dạng `<sn>:<operator>:<RecordID>`), thiếu RecordID thì `<sn>:<operator>:<personId>:<time>` |
| `device_sn` | str | `facesluiceId` |
| `event_type` | str | `operator` (hiện có `RecPush`) |
| `record_id` | str | `RecordID`: ID bản ghi trên máy, tăng dần |
| `person_id` | str | `personId` |
| `person_name` | str | `personName` (máy gửi kèm `persionName`, sai chính tả, cùng giá trị) |
| `custom_id`, `id_card`, `phone` | str | `customId`, `idCard`, `telnum` (`" "`, `"null"` được chuyển thành NULL) |
| `person_type` | str | `PersonType` (`0` = người trong danh sách trắng) |
| `verify_status` | str | `VerifyStatus` (`1` = mở cửa) |
| `similarity` | float | `similarity1` (%) |
| `direction` | str | `direction` (`entr`) |
| `open_door_way` | str | `OpendoorWay` |
| `rfid_card` | str | `RFIDCard` (`"0"` được chuyển thành NULL) |
| `event_time_local` | str | `time`, dạng `YYYY-MM-DD HH:MM:SS` theo giờ máy |
| `event_date` | str | Ngày theo giờ máy (dùng để lọc) |
| `event_ts_utc` | datetime | `time` đổi sang UTC theo `DEVICE_TZ` |
| `is_resend` | bool | `Sendintime == 0` (gửi lại / gửi bù) |
| `image_path` | str | Đường dẫn tương đối trong `IMAGE_DIR` |
| `raw_json` | text | Payload gốc (thay ảnh bằng `<N chars>`), giữ lại cho các trường chưa map |
| `received_at` | datetime | Thời điểm service nhận |

**`devices`**: `sn` PK, `name`, `ip`, `online`, `last_seen_at`, `last_heartbeat_at`,
`last_online_at`, `last_offline_at`, `alerted`, `updated_at`.

**`device_status_log`**: `sn`, `status` (`online` | `offline` | `lost` | `recovered`), `detail`, `at`.

**`outbox`**: `kind`, `payload` (JSON), `status` (`pending` | `done`), `attempts`,
`next_attempt_at`, `last_error`, `created_at`, `delivered_at`.

---

## 6. Giao thức MQTT của máy (khảo sát thực tế)

Dữ liệu dưới đây lấy từ máy thật ngày 2026-11-12. Mẫu đầy đủ nằm trong `samples/`. Máy kết nối
với client id = S/N, MQTT 3.1.1, keepalive 60s, và subscribe **`mqtt/face/2568049`** (kênh nhận lệnh).

| Topic | Hướng | `operator` | Ghi chú |
|---|---|---|---|
| `mqtt/face/basic` | máy → server | `Online` | Gửi khi kết nối và **mỗi 60s** |
| `mqtt/face/basic` | broker → server | `Offline` | **Last Will**: broker phát khi máy rớt (sau khoảng 90s) |
| `mqtt/face/heartbeat` | máy → server | `HeartBeat` | Mỗi 60s |
| `mqtt/face/2568049/Rec` | máy → server | `RecPush` | Bản ghi nhận diện, kèm ảnh |
| `mqtt/face/2568049` | server → máy | `PushAck` | **ACK bắt buộc** |
| `mqtt/face/2568049/Ack` | máy → server | `PushAck-Ack` | Máy xác nhận đã nhận lệnh |

```jsonc
// mqtt/face/basic
{"operator":"Online","info":{"facesluiceId":"2568049","username":"faceagent",
  "time":"2026-11-12 00:00:27","ip":"192.168.1.232","facesname":"Face1","wifiIp":""}}
// Khi máy dùng Wi-Fi: "ip":"" và "wifiIp":"192.168.1.183"

// mqtt/face/heartbeat
{"operator":"HeartBeat","info":{"facesluiceId":"2568049","time":"2026-11-12 00:00:27"}}

// mqtt/face/basic (Last Will)
{"operator":"Offline","info":{"facesluiceId":"2568049"}}

// mqtt/face/2568049/Rec  (QoS 1)
{"operator":"RecPush","info":{
  "customId":" ","personId":"711","RecordID":"21463","VerifyStatus":"1","PersonType":"0",
  "similarity1":"91.000000","similarity2":"0.000000","Sendintime":1,"direction":"entr","otype":"1",
  "persionName":"WIN_20261111_23_50_37_Pro","personName":"WIN_20261111_23_50_37_Pro",
  "facesluiceId":"2568049","facesluiceName":"Face1","idCard":"null","telnum":" ",
  "time":"2026-11-12 00:02:29","PushType":"0","OpendoorWay":"0","cardNum2":"1","RFIDCard":"0",
  "szQrCodeData":"","dwFileIndex":"9","dwFilePos":"222298112",
  "pic":"data:image/jpeg;base64,Qk0A4QAA…"}}
```

**Các điểm cần biết:**
- **Thời gian** dạng `YYYY-MM-DD HH:MM:SS`, **không có múi giờ** (giờ máy, +07:00).
- **Hầu hết giá trị là chuỗi**, kể cả số; riêng `Sendintime` là số. Giá trị rỗng có thể là `" "`, `""` hoặc `"null"`.
- **Ảnh** là base64 trong `pic`, dán nhãn `image/jpeg` nhưng **thực chất là BMP 120×160 24-bit**
  (khoảng 57 KB, magic `BM`). Service nhận dạng theo magic bytes và đổi sang JPEG (khoảng 7–8 KB).
- **ACK:** sau mỗi `RecPush`, máy chờ ACK khoảng 15s. Không có ACK thì máy **gửi lại đúng bản ghi
  đó** khoảng mỗi 16s và **các bản ghi sau phải xếp hàng chờ**. Định dạng ACK (dò bằng thực nghiệm,
  máy trả lời `code: 200`):
  ```json
  // server → mqtt/face/2568049
  {"operator":"PushAck","info":{"facesluiceId":"2568049","PushAckType":"2","SnapOrRecordID":"21465"}}
  // máy → mqtt/face/2568049/Ack
  {"messageId":"","operator":"PushAck-Ack","code":"200",
   "info":{"facesluiceId":"2568049","result":"ok","PushAckType":"2","SnapOrRecordID":"21465"}}
  ```
  Service **chỉ ACK sau khi đã lưu DB thành công**. Nếu lưu lỗi thì không ACK, máy sẽ gửi lại.
  Bản trùng vẫn được ACK.
- **Gửi bù:** bản ghi chưa được ACK nằm trong bộ nhớ máy. Khi có ACK, máy gửi tiếp bản tồn đọng
  với `Sendintime: 0`, **từ mới đến cũ** (21465 → 21464 → 21463), mỗi bản cách nhau khoảng 1s.
  Trên trang web của máy, cột *Trạng thái tải lên → MQTT* cho biết bản ghi đã được ACK chưa.

---

## 7. Vận hành và xử lý sự cố

| Việc | Lệnh |
|---|---|
| Xem log service | `docker logs -f face-bridge` |
| Xem máy chấm công kết nối broker | `docker logs face-mosquitto 2>&1 \| findstr 2568049` |
| Khởi động lại | `docker compose restart face-bridge` |
| Cập nhật code | `docker compose up -d --build face-bridge` |
| Sao lưu | Dừng service rồi copy thư mục `data/` (DB + ảnh) |
| Nạp lại từ log thô | `docker compose exec face-bridge python -m app.import_raw /app/data/raw/<ngày>.jsonl` (không gửi ACK, bỏ qua bản trùng) |
| Khảo sát message thô | Dừng service hoặc để chạy song song, rồi `python sniffer/sniffer.py` (cần `pip install paho-mqtt python-dotenv`) |

**Máy không gửi dữ liệu lên:**
1. `GET /devices/status`: xem `seconds_since_seen`.
2. `docker logs face-mosquitto`: có dòng `New client connected … as 2568049` không? Nếu thấy
   `not authorised` thì mật khẩu trên máy chấm công không khớp với `passwd`.
3. Không thấy máy kết nối: kiểm tra IP máy tính có đổi không (`ipconfig`), firewall
   (`Get-NetFirewallRule -Name FaceBridge-MQTT-1883`), và Docker Desktop có đang chạy không.
4. Sự kiện đến nhưng **cứ bị gửi lại**: ACK không tới máy. Xem log `face.mqtt`; kiểm tra topic
   `mqtt/face/<sn>/Ack` có `PushAck-Ack` không.

**Máy chấm công có 2 đường mạng:** dây (`192.168.1.232`) và Wi-Fi (`192.168.1.183`). Ngày
2026-11-12 máy đã tự chuyển sang Wi-Fi khi mất kết nối dây. Dữ liệu vẫn chạy bình thường, vì máy
chủ động kết nối tới máy tính, nhưng trang quản trị khi đó nằm ở IP Wi-Fi. `/devices/status` hiện
IP máy đang dùng.

---

## 8. Rollback về Timesoft

Chi tiết cấu hình gốc: [`docs/rollback-timesoft.md`](docs/rollback-timesoft.md).

1. Đăng nhập trang web của máy (`http://192.168.1.232` hoặc `http://192.168.1.183` nếu đang dùng
   Wi-Fi), mở trang cấu hình MQTT.
2. Đổi lại **4 ô**: Địa chỉ đám mây `jdi.timesoft.vn`, Cổng `18883`, Tên người dùng `timeface`,
   Mật khẩu của Timesoft. Các ô khác vẫn giữ nguyên như cũ (đối chiếu ảnh chụp
   `docs/mqtt-config-timesoft.png` nếu có). Bấm Lưu.
3. Kiểm tra trên Timesoft thấy máy online và có sự kiện mới.
4. (Tùy chọn) Dừng service: `docker compose down`, rồi gỡ firewall bằng `open-firewall.ps1 -Remove`.

Lưu ý:
- Bản ghi đã được service nội bộ ACK sẽ **không** được máy gửi lại cho Timesoft. Nếu cần, xuất
  từ `GET /events` để nhập vào Timesoft.
- Có thể chạy song song tạm thời: đổi máy về Timesoft nhưng vẫn để service chạy; service chỉ
  không nhận được dữ liệu mới.

---

## 9. Những gì chưa kiểm chứng

| Hạng mục | Tình trạng | Service xử lý thế nào |
|---|---|---|
| Sự kiện **người lạ** | Chưa có mẫu (đã bỏ qua khi khảo sát) | Mọi `operator` kết thúc bằng `Push` đều được lưu (`event_type` = operator) và ACK bằng `RecordID`/`SnapID`. `PushAckType`: `"2"` cho `RecPush`, `"1"` cho `StrSnapPush` (đã thử 16/11/2026 — ACK snap bằng "2" thì máy gửi lại mãi) |
| **Quẹt thẻ IC/RF** | Máy không có đầu đọc | Trường `RFIDCard` vẫn được lưu |
| **Ngắt kết nối có chủ đích** (tắt broker > 3 phút) | Chưa chạy | Đã có unit test cho cảnh báo `lost` / `recovered`. Đã quan sát thực tế: máy rớt khoảng 5 phút rồi tự kết nối lại; gửi bù bằng cơ chế ACK đã xác nhận |
| ACK với nhiều bản ghi tồn đọng lớn (hàng trăm) | Chưa thử | Mỗi bản ghi ACK riêng; DB chống trùng |
