# Quy ước làm việc của nhóm

## Git flow

| Nhánh | Vai trò |
|---|---|
| `main` | Bản đang chạy trên VPS. Merge vào đây là **deploy production**. Chỉ merge từ `develop` khi nghiệm thu. |
| `develop` | Nhánh tích hợp. Mọi tính năng merge vào đây qua Pull Request. |
| `feature/<mã>-<mô-tả>` | Mỗi task một nhánh, tách từ `develop`. Mã theo SRS, vd `feature/CHK-01-ma-qr-vao-cua`. |
| `fix/<mô-tả>` | Sửa lỗi, tách từ `develop` (hoặc `main` nếu hotfix production). |

Tạo nhánh nhanh: `./scripts/setup-git-flow.sh CHK-01 ma-qr-vao-cua`

Một nhánh có thể sửa cả `backend/` lẫn `frontend/` — đổi API và màn dùng API đó nên đi cùng một PR.

## Commit: Conventional Commits

Dạng `<loại>(<phạm vi>): <mô tả ngắn>`, ví dụ:

```
feat(check-in): cấp, xem, thu hồi mã QR vào cửa của khách
fix(contract): ký xong mới kích hoạt gói
feat(lead): màn lịch hẹn cho lễ tân
test(pricing): thêm ca giá sàn khi áp voucher
docs: cập nhật hướng dẫn triển khai
ci: bật integration test bắt buộc
```

Loại hay dùng: `feat`, `fix`, `refactor`, `test`, `docs`, `chore`, `ci`, `build`.
Phạm vi gợi ý: tên miền nghiệp vụ (`lead`, `contract`, `membership`, `catalog`, `check-in`, `hr`, `pos`…) hoặc `backend` / `frontend` / `deploy` khi thay đổi mang tính hạ tầng.

## Pull Request

1. Đẩy nhánh và mở PR vào `develop`, điền mẫu PR có sẵn.
2. Cần **1 người review**, không tự duyệt PR của mình.
3. CI phải xanh trước khi merge:
   - `Backend — build & unit test`
   - `Frontend — tsc, eslint, build`
   - `Backend — integration test` (khuyến nghị; sẽ thành bắt buộc khi đặt `IT_BAT_BUOC=true`)
4. Merge bằng squash hoặc merge commit, xóa nhánh sau khi merge.
5. PR `develop → main` = phát hành. Nếu có migration mới: chạy `backend/tools/prod_migrate.ps1` lên Supabase **trước** khi merge.

## Thay đổi database

- Migration mới đặt ở `backend/src/main/resources/db/migration/V<số>__<mô_tả>.sql`, số tăng dần, **không sửa** migration đã chạy ở môi trường nào.
- Thử trên DB test trước (`backend/tools/test_db.ps1 migrate`), rồi mới tới production.
- Báo cả nhóm trước khi push thay đổi schema để tránh trùng số migration.

## Một task được coi là xong khi

- Code đã merge vào `develop`, CI xanh.
- Có test (unit/integration) hoặc đã test tay theo kịch bản liên quan.
- Đổi API: Swagger đúng và `frontend/src/features/<màn>/api.ts` đã cập nhật cùng PR.

## Quy tắc code

- Tiền: số nguyên VNĐ, **chưa VAT** trừ khi tên trường ghi rõ. Thời điểm lưu UTC, hiển thị giờ Việt Nam.
- Mọi bảng có `tenant_id`; truy vấn đi qua service để RLS có hiệu lực.
- Backend thế hệ 2 trả lỗi dạng ProblemDetails (`title`, `status`, `errors`); frontend đọc `errors` gắn vào ô nhập.
- Chuỗi giao diện qua i18n (`frontend/src/lib/i18n/vi.json`, `en.json`), không viết cứng.
- Không commit mật khẩu, khóa bí mật, `.env.local`, `deploy/.env`, dữ liệu trong `backend/tools/dump/`.
