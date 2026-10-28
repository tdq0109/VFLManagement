# Triển khai & CI/CD — VFLManagement

Pipeline: `.github/workflows/ci-cd.yml`. File chạy trên VPS: thư mục `deploy/`.

## 1. Pipeline làm gì

```
Push / PR vào develop hoặc main
  └► Phát hiện thay đổi
       ├► backend/ đổi?  ► Build + unit test
       │                 ► Integration test (Postgres 17 + Redis thật)
       └► frontend/ đổi? ► tsc + eslint + next build

Push / merge vào main (thêm)
  └► Build 2 ảnh Docker ► ghcr.io/tdq0109/vflmanagement-backend:<sha>
  │                       ghcr.io/tdq0109/vflmanagement-frontend:<sha>
  └► SSH vào VPS ► deploy.sh <sha>
                   ├ pull ảnh, up -d
                   ├ chờ /api/suc-khoe báo "backend":"ok"
                   └ không lên trong 240 s → tự quay lui bản cũ
```

- Chỉ chạy phần thay đổi: PR chỉ sửa `frontend/` thì không chạy Maven.
- Test cần DB chạy trên Postgres dựng mới trong CI (Flyway V0 → mới nhất), **không bao giờ** nối vào Supabase.
- Integration test **chưa chặn deploy** (mới đưa vào CI lần đầu). Khi đã xanh ổn định, đặt biến repo `IT_BAT_BUOC = true` để bắt buộc.
- **Pipeline không chạy migration database.** Đổi schema → chạy `backend/tools/prod_migrate.ps1` (có preflight + backup) **trước** khi merge code cần schema mới. Backend production chạy `ddl-auto: validate` nên thiếu cột sẽ không khởi động được → deploy.sh tự quay lui, hệ thống cũ vẫn chạy.

## 2. Cài đặt lần đầu

### 2.1 Chuẩn bị VPS (một lần)

Cần Docker Engine + Docker Compose v2 (`docker compose version`).

```bash
# 1. User riêng cho deploy, được dùng docker
sudo adduser --disabled-password --gecos "" deploy
sudo usermod -aG docker deploy

# 2. Thư mục ứng dụng
sudo mkdir -p /opt/vfl-erp && sudo chown deploy:deploy /opt/vfl-erp

# 3. Khoá SSH cho GitHub Actions (tạo trên máy bạn, KHÔNG đặt passphrase)
ssh-keygen -t ed25519 -f vfl-erp-deploy -C "github-actions-deploy" -N ""
#    → nội dung vfl-erp-deploy.pub thêm vào /home/deploy/.ssh/authorized_keys trên VPS
#    → nội dung vfl-erp-deploy (khoá riêng) dán vào secret VPS_SSH_KEY

# 4. Lấy known_hosts cho secret VPS_KNOWN_HOSTS (chạy trên máy bạn)
ssh-keyscan -H <ip-hoặc-tên-vps>
```

```bash
# 5. Tạo .env trên VPS (đăng nhập bằng user deploy)
cd /opt/vfl-erp
# chép deploy/.env.example lên (hoặc chờ lần chạy CI đầu tiên tự chép), rồi:
cp .env.example .env && chmod 600 .env && nano .env
```

Điền trong `.env`:

| Biến | Giá trị |
|---|---|
| `BACKEND_IMAGE` / `FRONTEND_IMAGE` | `ghcr.io/tdq0109/vflmanagement-backend` / `ghcr.io/tdq0109/vflmanagement-frontend` (chữ thường) |
| `CRM_DB_URL` | Supabase → Connect → **Session pooler** (cổng 5432, `?sslmode=require`) |
| `CRM_DB_USERNAME` | `postgres.<project-ref>` |
| `CRM_DB_PASSWORD` | mật khẩu DB (bản mới — bản cũ đã lộ trong git history) |
| `APP_JWT_SECRET` | `openssl rand -base64 48` |
| `APP_PII_KEY` | **đúng khoá đang mã hoá CCCD trong DB** — khoá khác thì CCCD cũ không đọc được |
| `FRONTEND_PORT` | cổng trống trên VPS, mặc định 3000 |

### 2.2 Caddy

Thêm khối trong `deploy/Caddyfile.example` vào Caddyfile đang có, đổi tên miền, reload Caddy.

- Caddy **cài thẳng** trên VPS → `reverse_proxy 127.0.0.1:3000`.
- Caddy **chạy trong Docker** → thêm vào `.env`:
  `COMPOSE_FILE=docker-compose.yml:docker-compose.caddy-network.yml` và `CADDY_NETWORK=<mạng của Caddy>` (xem `docker network ls`),
  Caddyfile dùng `reverse_proxy vfl-erp-frontend:3000`.

Phải chạy qua HTTPS: cookie đăng nhập đặt cờ `Secure` ở production.

### 2.3 Cấu hình GitHub

**Settings → Environments → New environment** tên `production`. Đặt secrets trong environment này (hoặc ở mức repo):

| Secret | Giá trị |
|---|---|
| `VPS_HOST` | IP / tên miền VPS |
| `VPS_USER` | `deploy` |
| `VPS_SSH_KEY` | khoá riêng ở bước 2.1.3 (cả dòng `-----BEGIN…` / `-----END…`) |
| `VPS_KNOWN_HOSTS` | kết quả `ssh-keyscan -H` ở bước 2.1.4 (khuyên dùng, chống giả mạo máy chủ) |
| `VPS_PORT` | tuỳ chọn, mặc định 22 |

**Settings → Secrets and variables → Actions → Variables** (tuỳ chọn):

| Variable | Ý nghĩa |
|---|---|
| `VPS_DIR` | thư mục trên VPS, mặc định `/opt/vfl-erp` |
| `IT_BAT_BUOC` | `true` = integration test phải đạt mới deploy |

Tuỳ chọn: trong environment `production` bật **Required reviewers** để mỗi lần deploy phải có người bấm duyệt.

**Bảo vệ nhánh main** (Settings → Branches → Add rule cho `main`): bật *Require a pull request* và *Require status checks* → chọn `Backend — build & unit test`, `Frontend — tsc, eslint, build`.

Ảnh Docker nằm ở **Packages** của repo (private theo repo). VPS kéo ảnh bằng token tạm của lượt chạy CI — không cần tạo Personal Access Token.

## 3. Vận hành

```bash
ssh deploy@<vps>
cd /opt/vfl-erp

./deploy.sh status              # phiên bản đang chạy, container, sức khoẻ
./deploy.sh rollback            # quay về phiên bản trước
./deploy.sh <commit-sha>        # chạy đúng một phiên bản (ảnh phải còn trên máy hoặc đã docker login ghcr.io)

docker compose logs -f backend  # xem log
docker compose restart backend
```

- Chạy lại pipeline bằng tay: **Actions → CI/CD → Run workflow** (chạy toàn bộ test + build + deploy).
- Đổi `.env` trên VPS: sửa xong chạy `docker compose up -d` (không cần build lại ảnh).
- Redis giữ refresh token trong volume `vfl-erp_redis-data` → khởi động lại VPS không đăng xuất người dùng.
- VPS giữ 3 bản ảnh gần nhất ngoài bản đang chạy và bản trước; cũ hơn tự xoá.

## 4. Lưu ý bảo mật

- `backend/src/main/resources/application.yml` vẫn mang **mật khẩu Supabase, JWT secret và khoá PII mặc định** (để chạy local không cần biến môi trường). Production ghi đè hết qua `.env`, nhưng các giá trị đó đã nằm trong git → **đổi mật khẩu DB trên Supabase** và dùng JWT secret mới ở production.
- `backend/tools/dump/` chứa dữ liệu khách thật — đã nằm trong `.gitignore`, không được commit.
- Không đặt `CRM_FLYWAY_ENABLED=true` ở production.
