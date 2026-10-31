# Quy ước làm việc cho Claude (và mọi người) trong repo này

Đọc cùng `CONTRIBUTING.md`. Khi hai file khác nhau, file này thắng (chốt với chủ repo 30–31/10/2026).

## 1. Tác giả commit — chỉ tên chủ repo

Trước commit đầu tiên của mỗi phiên:

```bash
git config user.name "tdq0109"
git config user.email "taquang000@gmail.com"
```

- KHÔNG để Claude làm tác giả (`Claude <noreply@anthropic.com>`).
- KHÔNG thêm dòng `Co-Authored-By: Claude …`, `Claude-Session: …` vào commit message.
- KHÔNG thêm "Generated with Claude Code" / link phiên vào mô tả PR.
- Commit message theo Conventional Commits, viết tiếng Việt: `feat(contract): …`, `fix(hr): …`.

## 2. Luồng nhánh

1. Mỗi việc một nhánh `feature/<mô-tả>` hoặc `fix/<mô-tả>`, **tách từ `develop`** (không tách từ `main`).
2. Mở PR **vào `develop`**. Chờ CI xanh (`Backend — build & unit test`, `Backend — integration test`,
   `Frontend — tsc, eslint, build`) rồi mới báo xong.
3. `develop` chạy ổn → mở PR **`develop` → `main`**. Merge vào `main` = CD tự deploy lên erp.vfl.vn.
4. **Không** mở PR thẳng nhánh việc → `main`. Không push thẳng lên `develop` / `main`.
5. Không tự merge PR khi chủ repo chưa đồng ý.

Mở PR từ phiên Claude: `gh pr create` bị chặn (GraphQL) — dùng REST:

```bash
gh api repos/tdq0109/vflmanagement/pulls -X POST \
  -f base=develop -f head=<nhánh> -f title="<tiêu đề>" -F body=@pr.md
```

## 3. Migration database

- File mới: `backend/src/main/resources/db/migration/V<số>__<mô_tả>.sql`, số tăng dần, **không sửa**
  migration đã chạy. Thêm số mới vào danh sách trong `SchemaConformanceIT`.
- Backend KHÔNG tự chạy Flyway khi khởi động. Migration chạy tay lên Supabase **sau khi PR vào `develop`
  và trước khi merge `develop` → `main`**. Chủ repo chạy trên máy Windows (PowerShell, Docker Desktop):

```powershell
cd "E:\VFL Alpha Management\VFLManagement"
git checkout develop
git pull

$env:CRM_DB_URL      = "jdbc:postgresql://aws-0-ap-southeast-1.pooler.supabase.com:5432/postgres"
$env:CRM_DB_USERNAME = "postgres.qiqmbijuyrsxcxotfvmi"
$env:CRM_DB_PASSWORD = Read-Host "Mật khẩu DB"

cd backend
.\tools\prod_preflight.ps1         # 1. chỉ đọc
.\tools\prod_dump.ps1              # 2. backup (bắt buộc: -Migrate đòi dump trong 24 giờ)
.\tools\prod_migrate.ps1           # 3. xem trước: chỉ thấy đúng các V mới ở Pending
.\tools\prod_migrate.ps1 -Migrate  # 4. chạy thật
```

- Port **5432** (session pooler), không dùng 6543. Không dán SQL thẳng vào SQL Editor của Supabase.
- PR có migration: ghi rõ trong mô tả PR "chạy V<số> trước khi đưa lên `main`".

## 4. Dữ liệu thật

- Supabase production: project `qiqmbijuyrsxcxotfvmi` ("ERP VFL Alpha Management"), phục vụ erp.vfl.vn.
- Đọc (SELECT) để điều tra thì được. **Sửa dữ liệu chỉ khi chủ repo yêu cầu**, chạy trong một
  transaction, ghi `audit_logs` cho thay đổi tay.

## 5. Nghiệp vụ đã chốt (đừng làm ngược)

- Hợp đồng chỉ lập từ màn **Lead** (màn Hợp đồng / Khách hàng không có nút tạo mới).
- Một lead = một sale phụ trách. Hợp đồng ghi **tối đa 2 nhân viên tư vấn (Sale hoặc PT)**, chia đều
  doanh số; **bắt buộc có người bán**. Người lập hợp đồng (admin, lễ tân) **không phải** người bán.
- Doanh số / hoa hồng tính theo người bán được gán (`sales_attributions`), chưa gán thì sale phụ trách lead.
  **Đơn bán tại quầy (vé ngày, hàng lẻ) không tính hoa hồng** — nghiệp vụ lễ tân.
- Ngày hiển thị và ô nhập ngày luôn **dd/mm/yyyy** (dùng `NgayInput` / `NgayGioInput` / `ThangInput`,
  không dùng `<input type="date">` gốc).

## 6. Trả lời chủ repo

- Tiếng Việt. Ngắn gọn: làm gì, PR nào, CI ra sao, còn việc gì (migration, kiểm tay).
- Sổ lỗi vận hành: Google Sheets "Sổ lỗi VFL"
  (`https://docs.google.com/spreadsheets/d/1TPGSyqXMmm-viETFiB8AVh7C7u7WSGCmX_EBZW7Od-Q`).
