# face-bridge chạy trên máy chủ CRM (máy chấm công nối thẳng vào server)

Thay vì đặt một PC chạy bridge trong mạng CLB, broker MQTT + bridge chạy ngay trên máy chủ CRM (VPS hoặc máy
server). Máy chấm công ở mạng khác kết nối **ra** tới `IP server : cổng MQTT`.

```
Mạng CLB                                  Máy chủ CRM
┌───────────────────┐                     ┌──────────────────────────────────────────────────┐
│ DAH1017 ──────────┼── MQTT :1883 ──────▶│ face-mqtt ◀──▶ face-bridge ──(nội bộ)──▶ backend │
│ trình duyệt ──────┼── web ─────────────▶│ CRM                                              │
└───────────────────┘                     └──────────────────────────────────────────────────┘
```

> ⚠️ **MQTT 1883 không mã hoá.** Ảnh khuôn mặt (lệnh đăng ký) và mật khẩu MQTT đi dạng rõ giữa CLB và server.
> Dùng để **thử nghiệm**. Chạy thật cần MQTT-TLS (nếu firmware máy hỗ trợ) hoặc VPN router CLB ↔ server, hoặc
> quay về PC bridge trong CLB (`docker-compose.yml`, chỉ gọi ra bằng HTTPS).

## 1. CRM trên server (một lần)

1. Deploy nhánh có V60–V62 (`feat/cham-cong-khuon-mat-dah1017` hoặc sau khi merge), chạy migration, rồi
   `psql "<kết nối>" -v ON_ERROR_STOP=1 -f backend/tools/v60_cap_quyen.sql`.
2. Backend có `CRM_FACE_WEBHOOK_SECRET` (sinh: `openssl rand -hex 32`).
3. Web CRM → **Check-in ▾ Máy khuôn mặt → Thiết bị → Thêm máy**: S/N `2568049`, chọn CLB, mục đích.

Bridge gọi backend trong máy (không qua Caddy) nên **không** cần sửa Caddy cho đường này.

## 2. Dựng broker + bridge — chọn MỘT cách

### Cách A — server chạy stack `deploy/` (giống VPS)

Trong thư mục stack (VPS: `/opt/vfl` production, `/opt/vfl-test` bản test), thêm vào `.env`:

```
COMPOSE_PROFILES=caddy,face-device        # bản test: COMPOSE_PROFILES=face-device
FACE_MQTT_BRIDGE_PASS=<openssl rand -hex 24>
FACE_MQTT_DEVICE_USER=faceagent
FACE_MQTT_DEVICE_PASS=<openssl rand -hex 24>   # nhập vào máy chấm công
# FACE_MQTT_PORT=1883                     # bản test mặc định 1884
# FACE_BRIDGE_TAG=main                    # bản test: develop
```

Ảnh do CI build khi `face-bridge/` đổi trên `main` / `develop`. Nhánh chưa merge → build ngay trên server:

```bash
git clone … && cd VFLManagement
docker build -t ghcr.io/tdq0109/vflmanagement-face-bridge:local face-bridge
docker build -t ghcr.io/tdq0109/vflmanagement-face-mqtt:local face-bridge/mosquitto/server
# .env: FACE_BRIDGE_TAG=local
```

Chạy: `docker compose up -d face-mqtt face-bridge` (bản test: `vfl-test-face-mqtt vfl-test-face-bridge`).

### Cách B — chạy riêng bằng `docker-compose.server.yml` (build tại chỗ)

```bash
cd face-bridge
cp .env.server.example .env.server        # điền mật khẩu + CRM_FACE_WEBHOOK_SECRET
docker compose -f docker-compose.server.yml --env-file .env.server up -d --build
```

- Backend chạy trên chính máy này, cổng 8080 (jar / IntelliJ / cổng mở ra host): để trống `FACE_BRIDGE_WEBHOOK_URL`.
- Backend trong stack `deploy/` (không mở 8080 ra host): đặt
  `FACE_BRIDGE_WEBHOOK_URL=http://backend:8080/api/v1/tich-hop/thiet-bi-khuon-mat/su-kien`
  (bản test `vfl-test-backend`), `CRM_NETWORK=vfl_default` (test `vfl-test_default`) rồi chạy thêm
  `-f docker-compose.server.crm-net.yml`.

### VPS bản test (`/opt/vfl-test`, test.vfl.vn) — từng bước

Thứ tự quan trọng: **merge trước** (CI build ảnh `face-bridge` / `face-mqtt` tag `develop`), **rồi mới** bật profile —
bật trước thì deploy không kéo được ảnh và tự quay lui.

1. PR nhánh vào `develop`, merge. CI: unit test bridge → build 2 ảnh bridge → build backend / frontend → deploy test.
   Backend test chạy Flyway khi khởi động → V60–V62 tự lên DB test.
2. Cấp quyền FACE_* cho DB test (chạy lại mỗi lần nạp lại dữ liệu bằng `nap-du-lieu-tu-production.sh`, vì quyền
   chép từ production chưa có FACE_*). Từ máy có repo:
   ```bash
   ssh <vps> 'cd /opt/vfl-test && docker compose exec -T vfl-test-db psql -U postgres -d vfl_test -v ON_ERROR_STOP=1' \
     < backend/tools/v60_cap_quyen.sql
   ```
3. Sửa `/opt/vfl-test/.env` (mẫu ở cuối `.env.example`):
   ```
   CRM_FACE_WEBHOOK_SECRET=<openssl rand -hex 32>
   COMPOSE_PROFILES=face-device          # đang bật POC webcam thì: COMPOSE_PROFILES=face,face-device
   DEPLOY_SERVICES="vfl-test-backend vfl-test-frontend vfl-test-face-mqtt vfl-test-face-bridge"   # + vfl-test-face nếu bật POC
   FACE_MQTT_PORT=1884                   # 1883 để dành production
   FACE_MQTT_BRIDGE_PASS=<openssl rand -hex 24>
   FACE_MQTT_DEVICE_USER=faceagent
   FACE_MQTT_DEVICE_PASS=<openssl rand -hex 24>
   ```
   `DEPLOY_SERVICES` có 2 dịch vụ bridge → mỗi lần deploy kéo ảnh bridge mới (CI chỉ đăng nhập ghcr.io trong lúc
   deploy; kéo tay ngoài lúc đó cần `docker login ghcr.io`).
4. Chạy lại deploy để áp `.env`: GitHub → Actions → CI/CD → **Run workflow** trên `develop` (deploy = true).
   Hoặc trên VPS (đã `docker login ghcr.io`): `docker compose pull vfl-test-face-mqtt vfl-test-face-bridge && docker compose up -d`.
5. Mở cổng **TCP 1884**: firewall của nhà cung cấp VPS (nếu có) — đây là chỗ giới hạn theo IP CLB hiệu quả nhất.
   `ufw` KHÔNG chặn được cổng Docker publish; muốn chỉ cho IP CLB trên chính VPS:
   `sudo iptables -I DOCKER-USER -p tcp -m conntrack --ctorigdstport 1884 ! -s <IP-public-CLB> -j DROP`
   (bỏ dòng này nếu IP CLB thay đổi — FPT/Viettel thường cấp IP động / CGNAT).
6. https://test.vfl.vn → **Check-in ▾ Máy khuôn mặt → Thiết bị → Thêm máy**: S/N `2568049`, CLB, mục đích
   (DB test chép từ production chưa có máy này).
7. Máy chấm công → trang MQTT: Địa chỉ `103.90.227.243` (hoặc tên miền trỏ về VPS), Cổng `1884`,
   tài khoản `FACE_MQTT_DEVICE_USER` / `FACE_MQTT_DEVICE_PASS`. Máy chỉ nối MỘT broker — broker cũ (PC trong CLB)
   thôi nhận dữ liệu.
8. Kiểm tra trên VPS (`cd /opt/vfl-test`):
   ```bash
   curl -s http://127.0.0.1:8190/health              # mqtt_connected true, commands_url = vfl-test-backend
   curl -s http://127.0.0.1:8190/devices/status      # 2568049 online
   docker compose logs vfl-test-face-mqtt | grep "as 2568049"
   docker compose logs --tail 50 vfl-test-face-bridge
   ```
   test.vfl.vn có HTTPS thật nên camera trình duyệt dùng được khi đăng ký khuôn mặt.

## 3. Mở cổng MQTT

Máy chấm công phải mở được TCP tới `IP server : FACE_MQTT_PORT`.

- Linux (ufw), chỉ cho IP public của CLB: `sudo ufw allow from <IP-public-CLB> to any port 1883 proto tcp`
- Windows: `New-NetFirewallRule -DisplayName "MQTT may cham cong" -Direction Inbound -Protocol TCP -LocalPort 1883 -RemoteAddress <IP-CLB> -Action Allow`
- VPS cloud: mở thêm trong Security Group / firewall của nhà cung cấp.
- Server sau router: port-forward 1883 về server.

Kiểm tra từ một máy tính ở mạng CLB: `Test-NetConnection <IP-server> -Port 1883` → `TcpTestSucceeded : True`.

## 4. Cấu hình máy chấm công

Trên máy: nối Wi-Fi mạng CLB. Trang web của máy → **MQTT**:

| Ô | Giá trị |
|---|---|
| Địa chỉ đám mây | IP (hoặc tên miền) server |
| Cổng | `FACE_MQTT_PORT` (1883; bản test 1884) |
| Tên người dùng / Mật khẩu | `FACE_MQTT_DEVICE_USER` / `FACE_MQTT_DEVICE_PASS` |
| Topic | giữ nguyên (`mqtt/face/<sn>`, `mqtt/face/basic`, `mqtt/face/heartbeat`) |

Lưu. Giá trị cũ để quay lại: [rollback-timesoft.md](rollback-timesoft.md) và cấu hình PC bridge (`192.168.1.144`).

## 5. Kiểm tra

```bash
curl -s http://127.0.0.1:8090/health            # mqtt_connected: true, commands_url đúng backend
curl -s http://127.0.0.1:8090/devices/status    # 2568049 "online"
docker logs <face-mqtt> | grep "as 2568049"      # máy đã kết nối (client id = số serial)
docker logs <face-bridge> --tail 50
```

CRM → Máy khuôn mặt → Thiết bị: máy "Đang kết nối".

**Kịch bản thử**

1. Hồ sơ khuôn mặt → Đăng ký khuôn mặt → khách có gói đang hoạt động tại CLB của máy → ảnh → đồng ý → Lưu và gửi.
   Sau ~5–10 giây trạng thái máy "Đã đăng ký" (464 = ảnh không trích được mặt, chụp lại).
   Web vào bằng `http://IP` thì **camera trình duyệt không mở được** (chỉ HTTPS / localhost) → dùng *Chọn ảnh*.
2. Người đó quét mặt → Nhật ký: "Đã xử lý"; Check-in ▾ Tại quầy có lượt vào do `thietbi.2568049` ghi.

## 6. Bảo mật đã có / còn thiếu

- 2 tài khoản: bridge (đọc/ghi mọi `mqtt/face/#`) và máy chấm công. ACL theo client id (= số serial): máy chỉ đọc
  được lệnh của chính nó (`mqtt/face/<sn>`) và chỉ ghi sự kiện của nó (`mqtt/face/<sn>/+`, `basic`, `heartbeat`).
  Đã thử: tài khoản máy với client id khác KHÔNG ghi được vào topic lệnh hay sự kiện của máy 2568049.
- Mật khẩu chỉ nằm trong `.env` của server; broker dựng lại tài khoản mỗi lần khởi động (đổi mật khẩu = sửa `.env`
  + `docker compose up -d`, rồi sửa trên máy chấm công).
- API bridge chỉ mở `127.0.0.1`. Log thô MQTT tắt mặc định (có tên người).
- **Thiếu: mã hoá đường MQTT** (xem cảnh báo đầu trang). Kết thúc đợt thử: đóng cổng, `docker compose down`, xoá
  volume dữ liệu bridge (có ảnh sự kiện): `docker volume rm <project>_face-bridge-data`.
