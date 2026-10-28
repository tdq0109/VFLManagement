# DB TEST cục bộ (bản sao Supabase)

Mọi thay đổi DB được thử ở đây trước. Chỉ khi chạy ổn mới đẩy lên Supabase.

## Kết nối

| | |
|---|---|
| Container Docker | `crm-test-db` (image `postgres:17-alpine`), dữ liệu nằm trong volume `crm-test-db-data` |
| Host / Port | `localhost` / `55434` |
| Database | `vfl_crm_test` |
| User / Password | `postgres` / `vfl_test_pw` (mật khẩu chỉ dùng cho máy này) |
| DBeaver | kết nối **VFL CRM TEST (local 55434)** |

Để chạy backend trên DB test, đặt 3 biến môi trường sau:

```
CRM_DB_URL=jdbc:postgresql://localhost:55434/vfl_crm_test
CRM_DB_USERNAME=postgres
CRM_DB_PASSWORD=vfl_test_pw
```

Cổng: `55432` là DB của integration test, `55433` là `crm-local-db` (do `local_db.ps1` dựng), `55434` là DB test này.

## Lệnh (PowerShell, đứng ở thư mục `VLF_CRM_Backend`)

```
powershell -ExecutionPolicy Bypass -File .\tools\test_db.ps1 status    # đang chạy không, Flyway ở version nào, có migration chờ không
powershell -ExecutionPolicy Bypass -File .\tools\test_db.ps1 migrate   # chạy migration MỚI trong repo lên DB test
powershell -ExecutionPolicy Bypass -File .\tools\test_db.ps1 reset     # xoá DB test, nạp lại bản sao mới nhất trong tools\dump\
powershell -ExecutionPolicy Bypass -File .\tools\test_db.ps1 up | stop | psql
```

## Quy trình đưa một thay đổi DB lên

1. Viết migration mới trong `src\main\resources\db\migration`, ví dụ `V29__...sql`.
2. Chạy `test_db.ps1 migrate`. Lệnh này chỉ chạy trên DB test, không đụng Supabase.
3. Chạy backend trỏ vào DB test (3 biến ở trên), thử các màn có liên quan, xem dữ liệu trong DBeaver.
4. Nếu lỗi: sửa migration, chạy `test_db.ps1 reset` rồi quay lại bước 2.
5. Khi mọi thứ ổn mới đẩy lên Supabase, theo thứ tự: `tools\prod_preflight.ps1` → `tools\prod_dump.ps1` (backup) → `tools\prod_migrate.ps1` (xem trước) → `tools\prod_migrate.ps1 -Migrate`.

## Dữ liệu trong DB test

- Bản sao schema `public` của Supabase chụp ngày 04/10/2026. Gồm 100 bảng, 550 dòng, Flyway đã chạy tới V28.
- Đã kiểm tra khớp với Supabase bằng md5 của toàn bộ dữ liệu: `3094723fa0bc8b4116aaa8ffb7c7b3df`. Cấu trúc đã được so khớp, và cả 37 ca kiểm thử chức năng đều đạt.
- File bản sao: `tools\dump\supabase_snapshot_20261004.sql`. Thư mục `tools\dump\` nằm trong `.gitignore` vì file chứa **dữ liệu khách thật**: không commit, không gửi ra ngoài.
- Muốn có bản sao mới hơn: chạy `tools\supabase_pull.ps1` (sinh file `.dump`), rồi `test_db.ps1 reset`. Script luôn lấy file mới nhất.
- `tools\test_db\00_init.sql` dựng lại môi trường giống Supabase trước khi nạp dữ liệu:
  - các role `anon`, `authenticated`, `service_role`, `crm_app`;
  - schema `extensions` với pgcrypto, uuid-ossp, btree_gist;
  - search_path và múi giờ `Asia/Ho_Chi_Minh`.

## Lưu ý

- Dùng `postgres:17-alpine`, **không dùng** `postgres:17`. Bản Debian trixie đã bỏ tên múi giờ cũ `Asia/Saigon`, mà Java trên Windows gửi đúng tên này khi kết nối, nên DBeaver và backend đều gặp lỗi `FATAL: invalid value for parameter "TimeZone"`.
- Alpine sắp xếp chuỗi theo mã ký tự, còn Supabase sắp theo từ điển (en_US). Vì vậy `ORDER BY` theo tên có thể ra thứ tự khác Supabase, nhưng dữ liệu và ràng buộc vẫn giống hệt.
- User `postgres` trong container là superuser nên bỏ qua RLS, giống user `postgres` (BYPASSRLS) trên Supabase. Muốn thử RLS thì `SET ROLE crm_app` và đặt `app.tenant_id`.
