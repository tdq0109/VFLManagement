# VFLManagement – Hệ thống ERP/CRM chuỗi CLB VFL

Hệ thống quản lý chuỗi câu lạc bộ thể hình VFL: khách tiềm năng (lead 9 giai đoạn), khách hàng và hội viên, gói sản phẩm và bảng giá, hợp đồng và thu tiền, khuyến mãi và voucher, check-in bằng mã QR, lịch PT, bán vé quầy và đối soát ca, nhân sự và bảng lương, quản trị doanh nghiệp (đa tenant).

Repo này gộp hai repo cũ, **giữ nguyên toàn bộ lịch sử commit**:

| Thư mục | Repo gốc | Nhánh gộp |
|---|---|---|
| `backend/` | `minhminhhn/VLF_CRM_Backend` | `feature/srs-v2.1-pilot-readiness` (24/10/2026) |
| `frontend/` | `phucnh6997/CRM-VFL` | `tdq0109` (23/10/2026) |

Xem lịch sử một file như cũ: `git log --follow -- backend/src/main/resources/application.yml`.

## Công nghệ

| Thành phần | Công nghệ |
|---|---|
| Frontend | Next.js 16 (App Router), React 18, TypeScript 5, Tailwind CSS 3, TanStack Query 5 |
| Backend | Spring Boot 4.1 (Web, Data JPA, Security, Validation, Data Redis), Java 21, JWT (jjwt), Flyway, springdoc-openapi |
| CSDL | PostgreSQL 17 trên Supabase (Row-Level Security theo tenant), migration Flyway `V0 → V45` |
| Cache / phiên | Redis (refresh token) |
| Triển khai | Docker Compose trên VPS, Caddy (HTTPS), GitHub Actions + GHCR |

## Yêu cầu môi trường

- JDK 21 (dùng Maven Wrapper có sẵn, không cần cài Maven)
- Node.js 20.9 trở lên (đã thử Node 22 và 24)
- Docker Desktop (Redis và DB cục bộ)
- Git

## Chạy dự án

```bash
# 1. Redis (và DB cục bộ nếu cần) — xem docker-compose.yml
docker compose up -d redis

# 2. Backend – http://localhost:8080 (Swagger: http://localhost:8080/swagger-ui.html)
cd backend
./mvnw spring-boot:run          # Windows: .\mvnw.cmd spring-boot:run

# 3. Frontend – http://localhost:3000 (terminal khác)
cd frontend
cp .env.example .env.local      # DOTNET_API_URL=http://localhost:8080/api
npm install
npm run dev                      # Next + bộ dữ liệu mẫu cho màn chưa có API
```

Kiểm tra nhanh: `http://localhost:3000/api/suc-khoe` phải trả `"backend":"ok"`.

Chạy test:
- Backend: `cd backend && ./mvnw verify` (test cần DB tự bỏ qua). Có DB test: `./mvnw verify -Dcrm.test.db=true` — xem `backend/docs/handoffs/BE-13.md`.
- Frontend: `cd frontend && npm run kiem-tra` (tsc + eslint + build).

### Cấu hình

- Backend đọc kết nối từ biến môi trường `CRM_DB_URL`, `CRM_DB_USERNAME`, `CRM_DB_PASSWORD`, `CRM_REDIS_HOST`, `CRM_REDIS_PORT`; khoá `APP_JWT_SECRET`, `APP_PII_KEY`. Giá trị mặc định trong `application.yml` chỉ dành cho máy phát triển.
- DB cục bộ / DB test: `backend/tools/local_db.ps1`, `backend/tools/test_db.ps1`.
- **Migration production không chạy khi khởi động app** (`CRM_FLYWAY_ENABLED=false`). Dùng `backend/tools/prod_migrate.ps1` (preflight + backup + xác nhận).
- Frontend gọi backend qua proxy Next (`/api/*`); trình duyệt không cầm token (cookie httpOnly).

### Bảo mật

- `backend/src/main/resources/application.yml` và lịch sử git còn **mật khẩu Supabase, JWT secret, khoá PII dạng chữ thường** (giữ theo quyết định khi gộp repo). Repo phải để **private**; production ghi đè toàn bộ qua `deploy/.env` trên VPS. Nên đổi mật khẩu DB trên Supabase.
- `backend/tools/dump/` chứa dữ liệu khách thật — nằm trong `.gitignore`, không bao giờ commit.

## Cấu trúc thư mục

```
VFLManagement/
├── backend/                 Spring Boot (trước đây: VLF_CRM_Backend)
│   ├── src/main/java/vn/vfl/crm/
│   │   ├── config/          Security, ngữ cảnh tenant (RLS), Jackson, OpenAPI
│   │   ├── security/        JWT: tạo/kiểm token, filter, principal
│   │   ├── controller/      REST /api/v1, chia theo miền nghiệp vụ
│   │   ├── service/         Nghiệp vụ (mẫu Command / Query / Flow)
│   │   ├── entity/, repository/, dto/, exception/
│   ├── src/main/resources/db/migration/   Flyway V0 → V45
│   ├── src/test/            Unit test + integration test (gắn @RequiresTestDatabase)
│   ├── tools/               Script DB local / test / production
│   ├── docs/                Hợp đồng API, handoff BE-xx
│   └── Dockerfile
├── frontend/                Next.js (trước đây: CRM-VFL)
│   ├── src/app/             App Router: trang, route handler /api (proxy, auth)
│   ├── src/features/        Mỗi màn một thư mục: api.ts → hooks → components → Screen
│   ├── src/lib/             API client, auth, i18n, query keys, format
│   ├── src/packages/        Gói nội bộ: signature-pad, vietqr, xlsx-writer
│   ├── tools/               dev.mjs, mock-dotnet.mjs (dữ liệu mẫu)
│   └── Dockerfile
├── deploy/                  docker-compose, deploy.sh, mẫu .env và Caddyfile cho VPS
├── docs/                    Tài liệu chung, hướng dẫn triển khai
├── scripts/                 Tiện ích git flow
├── .github/                 CI/CD, mẫu Pull Request
└── docker-compose.yml       Redis + PostgreSQL cho môi trường dev
```

Quy tắc kiến trúc: controller không chứa nghiệp vụ; mọi thao tác ghi đi qua service có `@Transactional` (đặt `crm.tenant_id` cho RLS); frontend không truy cập CSDL, chỉ gọi backend qua proxy Next.

## CI/CD và triển khai

- Push / PR vào `develop` hoặc `main`: test phần có thay đổi (backend: build + unit test + integration test trên Postgres thật; frontend: tsc + eslint + build).
- Merge vào `main`: build ảnh Docker lên GHCR và deploy lên VPS, tự quay lui nếu bản mới không lên.

Hướng dẫn cài đặt VPS, Caddy và secrets: [`docs/TRIEN_KHAI.md`](docs/TRIEN_KHAI.md).

## Quy ước làm việc

Xem [CONTRIBUTING.md](CONTRIBUTING.md): git flow, đặt tên nhánh, Conventional Commits, quy trình Pull Request.
