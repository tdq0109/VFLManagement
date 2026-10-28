# Biên bản UI E2E: hợp đồng Family sinh hội viên cùng gói

**Ngày kiểm thử:** 25/09/2026  
**Môi trường:** FE `http://localhost:3000`, BE `http://localhost:8080`, PostgreSQL local `127.0.0.1:55434/crm_local`  
**Tài khoản:** `sysadmin`  
**Kết luận:** PASS

## 1. Phạm vi

Xác minh gói Family cho phép chọn nhiều khách trên một dòng hợp đồng; khi thu đủ và xác nhận thanh toán, hệ thống chỉ tạo một gói nhưng tạo/liên kết hồ sơ hội viên cho toàn bộ người tham gia.

## 2. Nhật ký các luồng đã test trên UI

### UI-FAM-01: Ba hội viên có sẵn dùng chung một gói

1. Mở `HD-00011`, kiểm tra dòng `E2E Gói Family 4 người` có ba người: E2E Family, E2E Hội Viên B, E2E Hội Viên A.
2. Ghi nhận đủ 4.000.000 đồng và bấm **Xác nhận đã thanh toán**.
3. Hợp đồng chuyển sang **Hoàn tất**, còn phải thu 0 đồng và cấp đúng một gói `MEM-000011` trạng thái `active`.
4. Mở gói từ hợp đồng, tab **Người sử dụng** hiển thị đúng cả ba người.
5. Mở riêng hồ sơ E2E Hội Viên A và E2E Hội Viên B; cả hai đều thấy `MEM-000011` trong tab **Gói**.

Kết quả: PASS.

### UI-FAM-02: Đủ sức chứa 4/4 và tự sinh hội viên cho khách mới

1. Tạo khách hàng `CUS-0002 - E2E Family Mới`, số điện thoại `0909250099`; màn Khách hàng xác nhận chưa có gói.
2. Lập `HD-00012`, chọn gói Family 4 người.
3. Chọn đủ bốn người: E2E Family, E2E Family Mới, E2E Hội Viên B, E2E Hội Viên A.
4. Form hiển thị **Đã chọn 4/4 người** và không còn ô thêm người thứ năm.
5. Lưu báo giá, chốt bán, ghi nhận đủ 4.000.000 đồng, xác nhận thanh toán.
6. Hợp đồng chuyển sang **Hoàn tất** và cấp đúng một gói `MEM-000012` trạng thái `active`.
7. Tab **Người sử dụng** của `MEM-000012` hiển thị đủ bốn người.
8. Danh sách Hội viên xuất hiện hồ sơ mới `HV-0002 - E2E Family Mới`.
9. Mở `HV-0002`, tab **Gói** hiển thị `MEM-000012`, trạng thái **Đang hoạt động**, hiệu lực đến 25/10/2026.

Kết quả: PASS.

## 3. Đối chiếu PostgreSQL

`HD-00012` có:

| Ghế | Khách hàng | Mã hội viên | Gói | Trạng thái |
| ---: | --- | --- | --- | --- |
| 1 | E2E Family | `MEM-E2E-2509-F` | `MEM-000012` | `active` |
| 2 | E2E Family Mới | `HV-0002` | `MEM-000012` | `active` |
| 3 | E2E Hội Viên B | `MEM-E2E-2509-B` | `MEM-000012` | `active` |
| 4 | E2E Hội Viên A | `MEM-E2E-2509-A` | `MEM-000012` | `active` |

Hợp đồng ở trạng thái DB `signed`, đơn hàng `confirmed`, gói có `max_participants_snapshot = 4`. Khách `CUS-0002` được tạo lúc 16:55:14; hồ sơ `HV-0002` được tạo lúc 16:56:08, đúng thời điểm xác nhận hợp đồng.

## 4. Bằng chứng ảnh

- [01 - Hợp đồng chờ xác minh](evidence/family-25-09/01-hop-dong-cho-xac-minh.png)
- [02 - Hợp đồng hoàn tất và cấp MEM-000011](evidence/family-25-09/02-hop-dong-hoan-tat.png)
- [03 - Ba người sử dụng chung MEM-000011](evidence/family-25-09/03-goi-family-nguoi-su-dung.png)
- [04 - Hồ sơ hội viên A thấy MEM-000011](evidence/family-25-09/04-hoi-vien-a-cung-goi-family.png)
- [05 - Form Family đủ sức chứa 4/4](evidence/family-25-09/05-form-family-du-4-nguoi.png)
- [06 - MEM-000012 có bốn người, gồm hội viên mới](evidence/family-25-09/06-goi-family-4-nguoi-co-hoi-vien-moi.png)
- [07 - Hồ sơ HV-0002 nhận MEM-000012](evidence/family-25-09/07-ho-so-hoi-vien-moi-nhan-goi-family.png)

## 5. Kiểm thử tự động sau UI

- Backend PostgreSQL thật: **747 PASS / 0 FAIL / 0 ERROR / 0 SKIP**.
- Test tập trung Family và xác nhận hợp đồng: **42 ca chạy, 0 lỗi**; một ca schema tự bỏ qua khi chạy riêng không bật cờ DB.
- Frontend: TypeScript 0 lỗi, ESLint 0 lỗi, `next build` thành công.

## 6. Dữ liệu test đã tạo

- `HD-00011` -> `MEM-000011` (3 người).
- `CUS-0002` / `HV-0002` - E2E Family Mới.
- `HD-00012` -> `MEM-000012` (đủ 4 người).
- Database riêng `crm_family_it` phục vụ integration test; runtime group `crm_app` vẫn là `NOLOGIN`, tài khoản test là `crm_app_it` kế thừa group này.
