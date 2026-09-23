# Runbook — đưa chuỗi migration V6 → V10 lên production

**Người thực hiện:** người có quyền DBA trên database production và quyền deploy backend.
**Người viết không chạy bước nào trong tài liệu này.** Chưa có lệnh nào được chạy trên
production.

---

## 1. Tình trạng đang biết

| Sự việc | Căn cứ |
|---|---|
| Production thiếu `contract_discounts`, backend không khởi động với `ddl-auto=validate` | Kiểm thử ngày 23/09 |
| `flyway.enabled: false` ở profile mặc định — **cố ý** (BE-13) | `application.yml` |
| Vì thế production **chưa từng chạy Flyway**. Đó mới là lý do thiếu bảng, không phải lỗi deploy | suy ra từ hai dòng trên |
| `sysadmin` đăng nhập được nhưng không có `ACCOUNT_VIEW`; menu Tài khoản ẩn đúng | Kiểm thử ngày 23/09 |

Việc cần làm gồm **hai phần tách biệt**, đừng gộp:

1. **Schema** — chạy chuỗi migration.
2. **Chính sách quyền** — cấp `ACCOUNT_*` cho vai trò quản trị. Đây là *quyết định của chủ
   đơn vị*, không phải một bước kỹ thuật. Migration cố ý không cấp quyền cho ai.

---

## 2. Cảnh báo phải đọc trước mọi thứ khác

### 2.1. Chuỗi thực sự chạy có thể là **V0.1 → V10**, không phải V6 → V10

```yaml
flyway.baseline-on-migrate: true
flyway.baseline-version: "0"
```

Flyway chỉ bỏ qua phiên bản **≤ 0**. `V0.1 > 0`, nên nếu production chưa có
`flyway_schema_history` thì **V0_1 cũng chạy**.

`V0_1__section_b_constraints_rls.sql` dài 1065 dòng: thêm ràng buộc, UNIQUE INDEX và bật RLS
lên các bảng đang có dữ liệu. Các lệnh `CREATE UNIQUE INDEX` trong đó **không có
`IF NOT EXISTS`**. Vài index là loại mà dữ liệu vận hành thật hay vi phạm:

- `uq_access_open_customer` — một khách có hai lượt vào chưa check-out
- `uq_employee_open_attendance` — một nhân viên có hai ca chưa chốt
- `uq_usage_initial_grant` — một entitlement có hai dòng `grant`

**Nếu rơi vào trường hợp này thì đây không còn là "chạy V6→V10". Phải diễn tập trên bản sao
production trước.**

### 2.2. `customers.has_phone` khoá toàn bảng

V6 thêm cột sinh `GENERATED ALWAYS AS … STORED` → **rewrite toàn bảng `customers`**, giữ
`ACCESS EXCLUSIVE LOCK` suốt thời gian đó. Bảng không đọc/ghi được. Chạy ngoài giờ.

### 2.3. `V9` đã đổi nội dung ngày 23/09

Hai ràng buộc chuyển sang `NOT VALID` vì bản cũ **làm đổ migration trên database có dữ liệu**
(chi tiết trong chú thích ngay trong file V9). Checksum vì thế đã đổi.

- Production chưa chạy V9 → **không ảnh hưởng**.
- Môi trường nào **đã** chạy V9 bản cũ (máy dev, staging) sẽ bị `validate-on-migrate` chặn →
  chạy `flyway repair` hoặc dựng lại DB đó.

---

## 3. Chuẩn bị

```bash
# 3.1. Backup — BẮT BUỘC, không có đường lùi nào khác cho mục 2.2
pg_dump --format=custom --file=prod-truoc-v6v10-$(date +%F-%H%M).dump "<chuỗi kết nối>"

# 3.2. Xác minh backup đọc được (một dump hỏng không phải backup)
pg_restore --list prod-truoc-v6v10-*.dump | head
```

Đặt lịch ngoài giờ. Thông báo tạm dừng ghi trong thời gian chạy.

---

## 4. Các bước

### Bước 1 — Preflight (chỉ đọc, không đổi gì)

**PowerShell (Windows):**

```powershell
.\crm\tools\prod_preflight.ps1
```

**Git Bash / Linux / macOS:**

```bash
bash crm/tools/prod_preflight.sh
```

Script tự đọc kết nối từ `application.yml` nên không ai phải gõ mật khẩu ra dòng lệnh; mật khẩu
không được in ra. Không có lệnh ghi nào trong đó.

Kết quả in ra màn hình và ghi vào `crm/tools/preflight.txt` bằng **UTF-8**. Đừng dùng
`> preflight.txt` của PowerShell — nó ghi UTF-16 và làm nát tiếng Việt. Đừng chạy bằng **WSL
bash**: Docker Desktop thường không chia sẻ vào distro đó nên script không có psql client.

Đọc **toàn bộ** output. Còn một `[BLOCK]` nào thì **dừng**, xử lý dữ liệu trước, chạy lại.

### Bước 2 — Hỏi Flyway nó định làm gì

> **Dùng kết nối TRỰC TIẾP, không qua pooler.** `application.yml` trỏ vào
> `aws-0-…-pooler.supabase.com`. Flyway giữ một advisory lock ở mức **session** để hai tiến
> trình migrate không chạy chồng nhau; qua pooler chế độ transaction thì lock đó mất giữa
> chừng. Đích đúng cho migration là `db.<project-ref>.supabase.co:5432`. Pooler dùng cho
> preflight và cho ứng dụng thì không sao.

Đây là câu trả lời có thẩm quyền, không phải suy đoán. `info` không thay đổi gì.

```bash
docker run --rm \
  -v "$(pwd)/crm/src/main/resources/db/migration:/flyway/sql" \
  flyway/flyway:10 \
  -url="jdbc:postgresql://<host>:<port>/<db>" \
  -user="<user>" -password="<pass>" \
  -baselineOnMigrate=true -baselineVersion=0 \
  -validateOnMigrate=true -outOfOrder=false \
  info
```

Đọc cột `State`. **Danh sách `Pending` chính là thứ sẽ chạy.** Nếu có `0.1` trong đó → quay lại
mục 2.1, dừng, diễn tập trên bản sao.

### Bước 3 — Chạy

```bash
# cùng tham số như bước 2, đổi `info` thành `migrate`
… migrate
```

Không dùng cách "bật `spring.flyway.enabled=true` rồi khởi động ứng dụng" cho lần đầu: nó gộp
migration với khởi động, và khi hỏng thì hỏng cả hai cùng lúc.

### Bước 4 — Xác minh schema

```bash
docker run --rm … info      # mọi mục phải là Success
```

```sql
-- Bảng mà backend đang chờ
SELECT to_regclass('public.contract_discounts'),
       to_regclass('public.contract_addenda'),
       to_regclass('public.operation_requests');

-- Ba mã quyền mới đã có trong từ vựng
SELECT code FROM permissions WHERE code LIKE 'ACCOUNT\_%' ORDER BY code;
-- kỳ vọng: ACCOUNT_MANAGE, ACCOUNT_ROLE_ASSIGN, ACCOUNT_VIEW
```

### Bước 5 — Khoảng hở của dữ liệu cũ

```sql
SELECT count(*) FROM contracts_signature_gap;
SELECT count(*) FROM memberships_quota_policy_gap;
```

Hai view này liệt kê dữ liệu tạo ra dưới luật cũ. **Không backfill bằng giá trị đoán** —
`signature_mode`/`content_hash` là bằng chứng ký trên chứng từ pháp lý, `quota_policy` quyết
định khách được dùng bao nhiêu lượt. Đối soát với hồ sơ thật, điền từng dòng, rồi:

```sql
ALTER TABLE public.contracts   VALIDATE CONSTRAINT ck_contracts_signed_evidence;
ALTER TABLE public.memberships VALIDATE CONSTRAINT ck_memberships_family_needs_policy;
```

Chưa đối soát xong cũng không sao: ràng buộc đã chặn mọi lối ghi MỚI ngay từ bây giờ.

### Bước 6 — Deploy backend, bật lại `ddl-auto=validate`

`validate` phải xanh. Nếu nó báo lệch cột, gần như chắc chắn là mục 1 của preflight: một bảng
đã tồn tại sẵn với hình dạng khác nên `CREATE TABLE IF NOT EXISTS` đã bỏ qua nó.

---

## 5. Cấp quyền — quyết định của chủ đơn vị, không phải bước kỹ thuật

Sau bước 4, màn Tài khoản **vẫn chưa hiện với ai**, kể cả `sysadmin`. Đó là thiết kế: migration
khai từ vựng, không cấp quyền (`SchemaConformanceIT.migrationsGrantNothing` ép điều này).

```bash
psql "<chuỗi kết nối>" -f crm/tools/demo_role_grants.sql -v tenant=<id tenant>
```

Trước khi chạy, chọn mức phân quyền:

| Muốn gì | Cấp thế nào |
|---|---|
| Chỉ quản trị làm mọi việc về tài khoản | cả 3 mã cho `ADMIN` (mặc định của script) |
| Giám đốc CLB mở được tài khoản nhưng **không** nâng quyền được ai | `ACCOUNT_VIEW` + `ACCOUNT_MANAGE` cho `DIRECTOR`; giữ `ACCOUNT_ROLE_ASSIGN` riêng cho `ADMIN` |
| Kiểm toán chỉ xem | `ACCOUNT_VIEW` |

`ACCOUNT_ROLE_ASSIGN` là mã nguy hiểm nhất trong catalog: ai gán được vai trò thì qua đủ bước
sẽ chạm tới mọi quyền đang tồn tại. Cấp nó là một quyết định, không phải một dòng lệnh.

Đăng xuất / đăng nhập lại để JWT mang quyền mới.

---

## 6. Rollback

Không có đường lùi bằng script. V6 rewrite `customers`, V9 `UPDATE` bảng `contracts` — cả hai
không đảo ngược được bằng `DROP COLUMN`.

**Đường lùi duy nhất là `pg_restore` từ dump ở mục 3.1.** Đó là lý do bước đó là bắt buộc.

Nếu Flyway dừng giữa chừng: mỗi file chạy trong một transaction, nên file đang đổ được rollback
trọn vẹn, nhưng các file TRƯỚC nó đã commit. `flyway info` cho biết đang đứng ở đâu. Sửa dữ
liệu rồi `flyway repair` + `migrate` lại, hoặc restore.

---

## 7. Những gì chưa ai kiểm

- **Chưa chạy trình duyệt hết luồng màn Tài khoản** với một tài khoản có đủ `ACCOUNT_*`. Mới
  kiểm được nhánh từ chối (ẩn menu + màn 403), chưa kiểm nhánh cho phép.
- **OpenAPI chưa mô tả `/api/v1/accounts`**.
- Toàn bộ chuỗi V6→V10 mới chỉ chạy trên database test bắt đầu từ rỗng, cộng với một lần dựng
  lại có dữ liệu cũ cho riêng V9. **Chưa lần nào chạy trên bản sao production thật.**
