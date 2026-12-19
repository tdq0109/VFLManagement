# Triển khai & CI/CD — VFLManagement

Pipeline: `.github/workflows/ci-cd.yml`. File chạy trên VPS: thư mục `deploy/` (trên VPS: `/opt/vfl`).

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
- **Migration production chạy trong `deploy.sh`** (từ 19/12/2026), khi `/opt/vfl/.env` có `MIGRATE_DB_USERNAME`:
  kiểm migration còn thiếu → `pg_dump` vào `BACKUP_DIR/pre-migrate-*.dump` (giữ 10 bản) → chạy migration lấy từ
  chính ảnh backend sắp lên (`vn.vfl.crm.migration.SchemaMigrationRunner`, cùng cấu hình `spring.flyway`) → rồi
  mới khởi động bản mới. Lỗi ở bước nào thì dừng, bản đang chạy giữ nguyên. Backend vẫn chạy với Flyway tắt và
  `ddl-auto: validate`.
  - Tài khoản `MIGRATE_*` phải sở hữu schema `public` (thường `postgres`); backend vẫn dùng `CRM_DB_*`.
  - Migration chỉ nên **thêm** (bảng, cột, ràng buộc nới): bản cũ vẫn chạy được trên schema mới nên quay lui ảnh an toàn.
    Xoá / đổi tên cột thì tách hai đợt (đợt 1 code thôi dùng cột, đợt 2 mới xoá).
  - Chưa đặt `MIGRATE_DB_USERNAME` thì như trước: chạy tay migration **trước** khi merge vào `main`.
- Deploy production và bản test dùng chung hàng đợi `deploy-vps` (không chạy song song trên cùng VPS).

## 2. VPS đang chạy

| | |
|---|---|
| Máy | `14.225.198.70` — Ubuntu 24.04, 10 nhân, 15 GB RAM |
| Địa chỉ | https://erp.vfl.vn (Caddy trong compose, profile `caddy`, tự gia hạn Let's Encrypt) |
| Thư mục | `/opt/vfl` — `docker-compose.yml`, `deploy.sh`, `.env`, `Caddyfile`, `caddy-sites/`, `backup.sh`, `backup/` |
| User | `vfl` (sudo + docker, chỉ đăng nhập bằng khoá). Root và mật khẩu SSH đã tắt. |
| Tường lửa | ufw: chỉ 22, 80, 443. Frontend `127.0.0.1:3000`, backend + Redis không ra ngoài. |
| DB | Supabase `qiqmbijuyrsxcxotfvmi` qua Session pooler |

Trước 28/10 hệ thống chạy bằng bộ cài tay (`VLF_CRM_Backend/tools/vps/`, `vfl-deploy.zip`): máy dev nén mã
nguồn, chép lên, **build trên VPS**. Từ khi chuyển sang CD, **CI build ảnh**, VPS chỉ kéo về và chạy;
không dùng `2_TRIEN_KHAI.cmd` nữa (chạy nó sẽ ghi đè `deploy.sh` / `docker-compose.yml` bằng bộ cũ).

### 2.1 Chuyển sang CD (một lần — đã làm thì bỏ qua)

Từ PowerShell trên máy đã có khoá SSH của `vfl` (`%USERPROFILE%\.ssh\id_ed25519`, do `1_CAI_VPS.cmd` tạo):

```powershell
cd "E:\VFL Alpha Management\VFLManagement"
ssh vfl@14.225.198.70 "mkdir -p /opt/vfl/upload/cd"
scp deploy/chuyen-sang-cd.sh deploy/docker-compose.yml deploy/deploy.sh deploy/Caddyfile deploy/.env.example vfl@14.225.198.70:/opt/vfl/upload/cd/
ssh vfl@14.225.198.70 "bash /opt/vfl/upload/cd/chuyen-sang-cd.sh"
```

`chuyen-sang-cd.sh`:
1. sao lưu `docker-compose.yml`, `deploy.sh`, `.env` cũ vào `/opt/vfl/legacy-<giờ>/`;
2. gắn tag `legacy` (tên ảnh GHCR) cho 2 ảnh đang chạy → lần deploy CI đầu tiên hỏng thì tự quay lui về đúng bản này;
3. thêm `IMAGE_TAG` vào `.env` — **giữ nguyên** mật khẩu DB, JWT, khoá CCCD, `DOMAIN`, `COMPOSE_PROFILES`;
4. đặt `docker-compose.yml` + `deploy.sh` mới, chạy lại bằng chính ảnh đang chạy (web gián đoạn ~30 giây),
   kiểm `/api/suc-khoe`; hỏng thì tự trả lại bộ cũ;
5. tạo khoá SSH riêng cho GitHub Actions và in đúng 5 secret + 1 biến cần đặt ở mục 2.2.

Cùng tên project `vfl` và tên volume với bộ cũ → phiên đăng nhập (Redis) và chứng chỉ HTTPS giữ nguyên.

### 2.2 Cấu hình GitHub

**Settings → Secrets and variables → Actions → Secrets** (giá trị do `chuyen-sang-cd.sh` in ra):

| Secret | Giá trị |
|---|---|
| `VPS_HOST` | `14.225.198.70` |
| `VPS_USER` | `vfl` |
| `VPS_PORT` | `22` |
| `VPS_KNOWN_HOSTS` | các dòng khoá máy chủ (chống giả mạo máy chủ) |
| `VPS_SSH_KEY` | khoá riêng `~vfl/.ssh/github-actions` (cả dòng `-----BEGIN…` / `-----END…`) |

**Variables:** `VPS_DIR = /opt/vfl` (mặc định cũng là `/opt/vfl`); tuỳ chọn `IT_BAT_BUOC = true`.

Tuỳ chọn: **Settings → Environments → production → Required reviewers** để mỗi lần deploy phải có người bấm duyệt.
**Bảo vệ nhánh main** (Settings → Branches): *Require a pull request* + *Require status checks* →
`Backend — build & unit test`, `Frontend — tsc, eslint, build`.

Ảnh nằm ở **Packages** của repo (private theo repo). VPS kéo ảnh bằng token tạm của lượt chạy CI — không cần Personal Access Token.

### 2.3 Cài máy mới (không phải VPS trên)

Ubuntu + Docker Compose v2, tạo user có quyền docker, `mkdir /opt/vfl`, chép `deploy/.env.example` thành
`/opt/vfl/.env` rồi điền (khoá CCCD phải đúng khoá đã mã hoá dữ liệu trong DB), trỏ DNS tên miền về máy,
mở ufw 80/443, đặt 5 secret như 2.2. Lần chạy CI đầu tự chép `docker-compose.yml`, `deploy.sh`, `Caddyfile`.

## 3. Vận hành

```bash
ssh vfl@14.225.198.70
cd /opt/vfl

./deploy.sh status              # phiên bản đang chạy, container, sức khoẻ
./deploy.sh rollback            # quay về phiên bản trước
./deploy.sh <commit-sha>        # chạy đúng một phiên bản (ảnh phải còn trên máy hoặc đã docker login ghcr.io)

docker compose logs -f --tail=100 backend
docker compose restart backend
docker compose exec caddy caddy reload --config /etc/caddy/Caddyfile   # sau khi sửa Caddyfile
```

- Chạy lại pipeline bằng tay: **Actions → CI/CD → Run workflow** trên `main` (test + build + deploy).
- Đổi `.env` trên VPS: sửa xong chạy `docker compose up -d` (không cần build lại ảnh).
- VPS giữ 3 bản ảnh gần nhất ngoài bản đang chạy và bản trước; cũ hơn tự xoá.
- Backup Supabase: `backup.sh` của bộ cũ vẫn ở `/opt/vfl`, chạy bằng cron (`crontab -l`).
- **Chỉ một backend nối Supabase:** backend chạy 6 job định kỳ (thông báo, quét tái tục…). Backend chạy trên
  máy dev mà trỏ vào Supabase sẽ sinh việc trùng — máy dev dùng DB local.

## 4. Lưu ý bảo mật

- `backend/src/main/resources/application.yml` vẫn mang **mật khẩu Supabase, JWT secret và khoá PII mặc định** (để chạy local không cần biến môi trường). Production ghi đè hết qua `.env`, nhưng các giá trị đó đã nằm trong git → **đổi mật khẩu DB trên Supabase** và dùng JWT secret mới ở production.
- `backend/tools/dump/` chứa dữ liệu khách thật — đã nằm trong `.gitignore`, không được commit.
- Không đặt `CRM_FLYWAY_ENABLED=true` ở production.

## 5. Bản test — test.vfl.vn (nhánh develop)

Chạy song song production trên cùng VPS, **tách hẳn dữ liệu**:

| | Production | Bản test |
|---|---|---|
| Địa chỉ | https://erp.vfl.vn | https://test.vfl.vn |
| Nhánh deploy | `main` | `develop` (CI job "Deploy bản test") |
| Thư mục VPS | `/opt/vfl` (project compose `vfl`) | `/opt/vfl-test` (project compose `vfl-test`) |
| Database | Supabase `qiqmbijuyrsxcxotfvmi` | Postgres 17 trong compose (`vfl-test-db`, volume `vfl-test_db-data`) |
| Migration | `deploy.sh` sao lưu rồi chạy trước khi khởi động (cần `MIGRATE_*` trong `.env`) | **tự chạy** khi backend test khởi động (Flyway) |
| Khoá JWT | khoá production | khoá riêng — đăng nhập hai bên không dùng chéo |
| Khoá CCCD (`APP_PII_KEY`) | khoá production | **cùng** khoá production (dữ liệu nhân viên chép từ production) |

Luồng: PR vào `develop` → merge → CI build ảnh + deploy test → thử trên test.vfl.vn → PR `develop` → `main`
→ production (`deploy.sh` tự sao lưu và chạy migration).

Caddy của production phục vụ luôn test.vfl.vn: frontend test nối vào mạng `vfl_default` với tên
`vfl-test-frontend`. Mọi dịch vụ test có tiền tố `vfl-test-` để không trùng tên DNS `frontend` / `backend`
của production trên mạng đó.

### 5.1 Cài lần đầu (một lần)

1. **DNS:** bản ghi `A` `test.vfl.vn` → `14.225.198.70` (nếu dùng Cloudflare: tắt proxy — mây xám — để Caddy
   tự xin chứng chỉ).
2. **VPS** (user `vfl`):

   ```bash
   sudo mkdir -p /opt/vfl-test && sudo chown vfl:vfl /opt/vfl-test
   ```

   Chép `deploy/test/.env.example` lên thành `/opt/vfl-test/.env` (hoặc chờ lượt CI đầu chép `.env.example`
   rồi `cp .env.example .env`), `chmod 600 .env`, điền:
   - `TEST_DB_PASSWORD` = `openssl rand -hex 24`
   - `APP_JWT_SECRET` = `openssl rand -base64 48` (KHÁC production)
   - `APP_PII_KEY` = đúng giá trị trong `/opt/vfl/.env`
3. **Caddy:** `cp /opt/vfl-test/test.caddy /opt/vfl/caddy-sites/test.caddy` rồi
   `cd /opt/vfl && docker compose exec caddy caddy reload --config /etc/caddy/Caddyfile`.
4. **Deploy lần đầu:** merge một PR vào `develop` (hoặc Actions → CI/CD → Run workflow trên nhánh `develop`).
   Backend test dựng schema V0 → mới nhất (lần đầu ~2–4 phút; deploy.sh chờ `HEALTH_TIMEOUT=420` giây).
5. **Nạp dữ liệu cấu hình từ production:**

   ```bash
   cd /opt/vfl-test && ./nap-du-lieu-tu-production.sh
   ```

   Chép doanh nghiệp, CLB, tài khoản + phân quyền, sản phẩm + giá + quyền lợi, khuyến mãi, danh mục. **Không**
   chép khách, lead, hợp đồng, tiền. Đăng nhập test.vfl.vn bằng đúng tài khoản / mật khẩu production.

GitHub: dùng lại các secret `VPS_*` đang có; environment `test` tự tạo ở lượt chạy đầu (tuỳ chọn đặt
Required reviewers). Biến tuỳ chọn `VPS_TEST_DIR` (mặc định `/opt/vfl-test`).

### 5.2 Hằng ngày

| Việc | Lệnh (trên VPS) |
|---|---|
| Xem phiên bản / sức khoẻ | `cd /opt/vfl-test && ./deploy.sh status` |
| Quay lui bản test | `cd /opt/vfl-test && ./deploy.sh rollback` |
| Làm sạch dữ liệu test, nạp lại cấu hình mới nhất của production | `cd /opt/vfl-test && ./nap-du-lieu-tu-production.sh` |
| Chép TOÀN BỘ dữ liệu production sang test (khách, lead, hợp đồng, tiền…; hai bên phải cùng phiên bản migration) | `cd /opt/vfl-test && ./nap-du-lieu-tu-production.sh --tat-ca` |
| Log backend test | `cd /opt/vfl-test && docker compose logs -f --tail=200 vfl-test-backend` |
| psql vào DB test | `cd /opt/vfl-test && docker compose exec vfl-test-db psql -U postgres vfl_test` |
| DBeaver từ máy mình | SSH tunnel `vfl@14.225.198.70` → `localhost:55434`, DB `vfl_test`, user `postgres`, mật khẩu `TEST_DB_PASSWORD` |
| Xoá hẳn bản test (cả DB) | `cd /opt/vfl-test && docker compose down -v` |

- Một migration lỗi trên bản test: backend test không lên → deploy.sh tự quay lui ảnh, nhưng **DB test có thể đã
  chạy nửa chừng**. Sửa migration bằng một V mới; muốn làm lại từ đầu thì `docker compose down -v` rồi deploy lại
  + nạp dữ liệu.
- Ảnh Docker dùng chung với production; `PRUNE_KEEP_FROM=/opt/vfl` trong `.env` test để bản test không dọn mất ảnh
  production cần cho quay lui.
- RAM: bản test giới hạn backend 1,5 GB, frontend 768 MB, DB 768 MB (VPS 15 GB, production backend 3 GB).
