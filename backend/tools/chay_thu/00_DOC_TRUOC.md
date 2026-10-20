# Chạy thử — các việc hạn 15–16/10/2026

Thư mục này là `VLF_CRM_Backend\tools\chay_thu`. Mỗi file `.cmd` làm một việc: bấm đúp để chạy. Kết quả ghi vào `log\` (thư mục này không đưa vào git). Xong việc nào thì báo lại cho Claude câu ghi ở cuối màn hình.

Mọi script đều làm như sau:
- Hiện trước những gì sắp làm.
- Chỉ ghi lên Supabase sau khi bạn gõ đúng chữ xác nhận `GHI` hoặc `MIGRATE`.
- Script nào ghi lên Supabase thì đòi bản sao lưu làm trong 24 giờ trước đó.
- Mật khẩu chỉ gõ lúc chạy, không lưu vào file nào.

Cần có: Docker Desktop đang chạy (để chạy psql, pg_dump, flyway), git, JDK 21 và Node.

## Mã phân hệ lõi đã nằm trong repo gốc

Claude đã ghi thẳng mã vào `VLF_CRM_Backend` và `CRM-VFL` ngày 15/10, trên nhánh đang dùng (`tdq0109`). Không cần tạo nhánh mới. Thay đổi đang ở dạng chưa commit; muốn xem đã đổi gì thì chạy `git status` / `git diff`, muốn bỏ một file thì `git restore <file>`.

VFL_TEST chỉ được đọc để lấy mã; không chạy gì ở đó nữa.

**Frontend** — 84 file, gồm:
- Lịch PT, CLB, Xếp ca HLV.
- 4 màn vận hành Lead: SLA, Lịch hẹn, Lễ tân, Tập thử.
- Lead 9 giai đoạn, hồ sơ khách SRS.
- Vai trò SRS ở menu và quyền.
- Báo lỗi 502 khi backend tắt.

**Giữ bản gốc:** cookie `vfl_at`, mock cổng 5099, `next.config`, `package.json`.

Frontend đã qua tsc, eslint và next build trong sandbox.

**Backend:**
- 21 file Java mới, 33 file Java sửa (cùng các phân hệ trên, job hết hạn gói, job huỷ đơn nháp, chống trùng lead).
- Migration V29–V33 và `tools\srs_vai_tro_quyen.sql`.
- **Giữ bản gốc:** `application.yml`.
- Không còn cấu hình riêng của bản test (đã quét `8180`, `55434`, `vfl_crm_test`, `VFL_TEST_`).

**Test của backend (16/10):** thêm 3 test mới (quyền SRS, hồ sơ khách, Lead 9 giai đoạn), cập nhật 2 test tích hợp theo VFL_TEST, sửa 5 unit test cũ cho khớp mã mới (OrderService có thêm phần kiểm hồ sơ khách, mã quyền đổi yêu cầu gói, giai đoạn `caring` cũ). Bước build dịch cả test (`-DskipTests`: dịch nhưng chưa chạy).

## Thứ tự chạy

| # | Bấm | Việc trong kế hoạch | Ghi vào đâu | Khi nào |
|---|---|---|---|---|
| 1 | `1_BUILD_BE_FE.cmd` | 5: build BE + FE của repo gốc | — | 15/10 |
| 2 | Đổi mật khẩu DB (mục dưới) | 6 | Supabase | 15/10 |
| 3 | `2_SAO_LUU_SUPABASE.cmd` | 6: sao lưu | `VLF_CRM_Backend\tools\dump` (không vào git) | 15/10 |
| 4 | `3_DON_LEAD_KHONG_CLB.cmd` | 3: gắn CLB hoặc đóng các lead không có CLB | Supabase | 15/10 |
| 5 | `4_V29_V33_SUPABASE.cmd` | 7: V29→V33, quyền SRS, luật Lịch PT theo QĐ12 | Supabase | 16/10 |
| 6 | `5_TAI_KHOAN_CHAY_THU.cmd` | 2: tài khoản 7 vai trò tại CLB chạy thử | Supabase | 16/10, sau bước 5 |

**Việc 2 phải chạy sau bước 5:** các vai trò Sale, Lễ tân, Thu ngân, Quản lý PT chỉ có trên Supabase sau khi chạy V30 và file cấp quyền SRS.

**Lưu ý:** backend repo gốc giờ cần DB ở V33. Chưa trỏ backend vào Supabase cho tới khi chạy bước 5.

## Đổi mật khẩu DB (việc 6)

1. Mở Supabase Dashboard → Project Settings → Database → **Reset database password**. Lưu mật khẩu mới vào chỗ giữ bí mật.
2. Lấy host trong Dashboard → **Connect** → **Session pooler** (cổng 5432).
3. Đặt biến môi trường để backend và các script dùng chung. Chạy trong PowerShell, rồi mở cửa sổ mới:
   ```
   setx CRM_DB_URL "jdbc:postgresql://<host session pooler>:5432/postgres?sslmode=require"
   setx CRM_DB_USERNAME "postgres.qiqmbijuyrsxcxotfvmi"
   setx CRM_DB_PASSWORD "<mật khẩu mới>"
   ```
   Nếu không đặt biến, mỗi script sẽ hỏi host, user và mật khẩu.

   **Lưu ý:** `application.yml` không chứa mật khẩu và không cần sửa.

## Đã kiểm trong sandbox (15/10)

- Dựng DB từ V0 đến V28 của repo gốc, kèm dữ liệu giống Supabase (3 CLB, 9 lead, 6 lead không có CLB). Trên DB đó, V29–V33, file cấp quyền SRS và luật Lịch PT chạy không lỗi. Chạy lại lần hai cũng không tạo bản ghi trùng.
- Các script 2–5 chạy trọn luồng với Docker giả lập, gồm cả nhánh lỗi: CLB sai, lead đã đổi, thiếu vai trò, thiếu mật khẩu. Mật khẩu không xuất hiện trong log.
