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

## 2. Đã diễn tập trên bản sao production — kết quả đo được

Không còn phỏng đoán. Ngày 23/09 đã `pg_dump` schema `public` (396 KB, chỉ đọc), restore vào
container cục bộ và chạy thử trọn chuỗi. Chi tiết: `CRM_Implementation_Evidence` §EV-REHEARSE.

### 2.1. Chuỗi thật là **V0.1 → V10**

Production **không có** `flyway_schema_history`. Với `baseline-version: "0"`, Flyway đánh dấu 0
rồi áp dụng mọi phiên bản > 0 — mà `V0.1 > 0`.

**Không thể bỏ qua V0.1 để chỉ chạy V6→V10**: V6 tạo policy RLS gọi `crm_current_tenant_id()`,
hàm do V0.1 định nghĩa. Thử rồi, đổ ngay.

### 2.2. Schema production do Hibernate sinh, không phải do V0

`tenants` có cột xếp theo alphabet, **không cột nào có DEFAULT**, và tenant hiện tại mang code
`'VFL'` viết hoa. Hệ quả đã gặp: V0.1 đổ ở dòng 19.

Câu lệnh bootstrap cũ vừa trông cậy vào DEFAULT (không có → lỗi NOT NULL), vừa dùng
`ON CONFLICT (code)` chỉ khớp đúng `'vfl'` nên **sẽ tạo tenant thứ hai**. Đã sửa: chỉ mồi khi
bảng rỗng, ghi đủ mọi cột NOT NULL.

Lưu ý còn lại: V0 có `ck_v2_tenants_2 CHECK (code = lower(code))`. Dữ liệu `'VFL'` sẽ vi phạm
nếu ràng buộc đó từng được áp. V0 không nằm trong chuỗi sắp chạy nên hiện không sao.

### 2.3. Quy mô lệch: **đúng 1 dòng trên 1065**

Chạy trọn V0.1 không `ON_ERROR_STOP` rồi đếm: **1 lỗi**, chính là dòng 19. 1064 dòng còn lại áp
sạch lên dữ liệu production.

### 2.4. Sau khi sửa, trọn chuỗi chạy sạch và ứng dụng khởi động được

```
OK  V0.1 · V1 · V2 · V3 · V4 · V5 · V6 · V7 · V8 · V9 · V10

tenants: 1          ← không sinh tenant lạ
customers: 8   contracts: 2   users: 6     ← dữ liệu nguyên vẹn
permissions: 42 → 49   (đủ ACCOUNT_VIEW / ACCOUNT_MANAGE / ACCOUNT_ROLE_ASSIGN)
bảng mới: contract_discounts, contract_addenda, operation_requests, promotion_branches
contracts_signature_gap: 0     memberships_quota_policy_gap: 0
```

Ứng dụng chạy lên bản sao đã migrate với `ddl-auto=validate`: **`Started CrmApplication`**,
0 lỗi schema. Ba bảng Hibernate tạo sẵn (`promotions`, `promotion_products`, `vouchers`) khớp
entity, không cần sửa tay.

### 2.5. Đã chạy bằng CHÍNH Flyway, không chỉ bằng psql

`flyway migrate` trên bản sao:

```
Successfully baselined schema with version: 0      ← V0 bị bỏ qua, đúng thiết kế
Successfully applied 11 migrations … now at version v10      rc=0
```

Lưu ý khi đọc bước 2: `flyway info` lúc chưa có bảng lịch sử sẽ liệt kê **cả V0** là `Pending`.
Đó là bình thường — baseline chỉ xảy ra lúc `migrate`. Không hoảng khi thấy V0 trong danh sách.

### 2.6. Hai hội viên sẽ bị cách ly

```
WARNING: BE-03: 2 member row(s) hold a status outside active/blocked/archived
member_id 5 → 'frozen'      member_id 9 → 'cancelled'
```

Đó là từ vựng của `memberships.status` bị đặt nhầm vào `members.status`. V3 chép sang
`members_status_quarantine`, **không sửa dữ liệu**, và **không** thêm `ck_members_1`.

Migration vẫn thành công. Nhưng sau đó ràng buộc `ck_members_1` sẽ KHÔNG tồn tại cho tới khi
nghiệp vụ quyết hai dòng này. Đây là việc cần giao cho người phụ trách, không phải việc của
migration.

### 2.7. `customers.has_phone` — cảnh báo cũ không còn đáng kể

Cột sinh `GENERATED … STORED` vẫn rewrite toàn bảng, nhưng bảng chỉ có **8 dòng**. Thời gian
khoá không đáng kể ở cỡ này.

### 2.8. `V0.1` và `V9` đã đổi nội dung ngày 23/09

Checksum đã đổi. Production chưa chạy file nào nên **không ảnh hưởng**. Môi trường nào đã chạy
bản cũ (máy dev, staging) sẽ bị `validate-on-migrate` chặn → `flyway repair` hoặc dựng lại.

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

### Bước 2 — Xem Flyway định làm gì (không ghi)

```powershell
.\crm\tools\prod_migrate.ps1
```

Không có `-Migrate` thì script chỉ chạy `flyway info`. Kỳ vọng: `0` đến `10` đều `Pending`.

**V0 xuất hiện trong danh sách là bình thường** — chưa có bảng lịch sử nên Flyway liệt kê hết;
baseline chỉ xảy ra lúc `migrate`, và đã xác nhận trên bản sao là nó bỏ qua V0.

Về kết nối: `application.yml` trỏ vào pooler Supabase ở **port 5432 = session mode**, giữ được
advisory lock nên Flyway chạy đúng. Chỉ **port 6543 (transaction mode)** mới làm mất lock —
script từ chối thẳng nếu thấy 6543. Muốn dùng kết nối trực tiếp thì truyền `-DbHost` / `-DbUser`
(direct host của Supabase thường chỉ có IPv6, có thể không tới được).

### Bước 3 — Chạy

```powershell
.\crm\tools\prod_migrate.ps1 -Migrate
```

Script tự chặn nếu không có bản dump nào trong 24 giờ qua, in lại `info`, rồi hỏi gõ `MIGRATE`
để xác nhận trước khi ghi. Sau khi chạy nó in `info` lần nữa.

Không dùng cách "bật `spring.flyway.enabled=true` rồi khởi động ứng dụng": nó gộp migration với
khởi động, và khi hỏng thì hỏng cả hai cùng lúc.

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

Trên dữ liệu production hiện tại **cả hai view đều rỗng** (không hợp đồng đã ký, không gói
nhiều người), nên chạy `VALIDATE` được ngay, không phải chờ đối soát.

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
- **Chưa chạy gì trên production.** Hành động duy nhất chạm production tới giờ là `pg_dump`
  (chỉ đọc) và preflight (chỉ đọc).
- Diễn tập chạy trên **PostgreSQL 17** cục bộ. Nếu server Supabase là phiên bản khác thì hành
  vi có thể lệch — `flyway info` ở bước 2 sẽ lộ ra trước khi ghi gì.
- Ứng dụng kết nối production bằng role **`postgres` (superuser)**, nên mọi policy RLS mà V0.1
  sắp dựng lên **không có tác dụng**. Toàn bộ cách ly tenant hiện do mã Java giữ. Việc tách
  role runtime không bypass RLS là một ticket riêng, không nằm trong lần migrate này.
- **Mật khẩu production nằm plaintext trong `application.yml`** và đã đi qua log phiên làm
  việc ngày 23/09. Nên đổi và chuyển sang biến môi trường, độc lập với migration.
