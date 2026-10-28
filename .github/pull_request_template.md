## Mô tả
<!-- Nghiệp vụ nào trong SRS (vd CHK-01, TC-18)? Màn nào? -->

## Đã làm
-

## Cách kiểm tra
<!-- Lệnh test (./mvnw verify, npm run kiem-tra) / các bước test tay / kịch bản chạy thử liên quan -->

## Checklist
- [ ] Backend và frontend build thành công (CI xanh)
- [ ] Có test hoặc đã test tay theo kịch bản liên quan
- [ ] Đổi API: Swagger đúng và `frontend/src/features/*/api.ts` đã cập nhật cùng PR
- [ ] Có migration mới: đã thử trên DB test; đã ghi chú cần chạy `prod_migrate.ps1` trước khi lên `main`
- [ ] Không commit mật khẩu, khóa bí mật, `.env.local`, `deploy/.env`, dữ liệu `tools/dump/`
- [ ] Tên nhánh theo quy ước `feature/<mã>-<mô-tả>`
