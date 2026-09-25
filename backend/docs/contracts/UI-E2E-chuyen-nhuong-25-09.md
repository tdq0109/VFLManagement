# UI E2E chuyển nhượng một chỗ trong gói Family — 25/09/2026

## Phạm vi và môi trường

- FE: `http://localhost:3000`
- BE: `http://localhost:8080`
- PostgreSQL 18.6 local: `127.0.0.1:55434/crm_local`
- Gói kiểm thử: `MEM-000012`, hợp đồng `HD-00012`, tối đa 4 người.
- Tài khoản tạo yêu cầu: `transfer_approver`.
- Tài khoản duyệt và áp dụng: `sysadmin`.
- Chính sách P05 local: đã cấu hình, không bắt người nhận cùng CLB, booking tương lai giữ tên người cũ, có thu phí nhập tay.

## Luồng UI đã kiểm

| # | Ca kiểm thử | Kết quả |
|---|---|---|
| 1 | Tạo yêu cầu chuyển `E2E Family Mới` sang khách đang có gói hoạt động, phí 150.000đ | Yêu cầu tạo được từ dữ liệu cũ; khi áp dụng bị chặn đúng với `MEM-000009` |
| 2 | Tenant chưa cấu hình P05 | Áp dụng bị chặn fail-closed, không thay đổi người sử dụng |
| 3 | Người tạo tự duyệt | Không có nút phê duyệt; đổi sang tài khoản khác mới duyệt được |
| 4 | Rút yêu cầu đã duyệt nhưng không còn hợp lệ | Huỷ thành công, không thay đổi gói |
| 5 | Tạo yêu cầu mới với người nhận chưa có hồ sơ khách/hội viên | Tạo khách mới, phụ lục `HD-00012/PL01` và phí 150.000đ |
| 6 | Áp dụng sau duyệt nhưng trước khi ký phụ lục | Bị chặn đúng: “Phụ lục ... chưa được ký” |
| 7 | Ký giấy phụ lục rồi áp dụng | Thành công, yêu cầu và phụ lục chuyển sang đã áp dụng |
| 8 | Kiểm tra người dùng Family sau chuyển | Chỉ một chỗ đổi chủ; ba người còn lại giữ nguyên |
| 9 | Cảnh báo P05 sau khi đã cấu hình | Đã sửa; danh sách và chi tiết không còn cảnh báo sai |

## Đối soát dữ liệu sau áp dụng

- Yêu cầu `id=4`: `applied`, `old_participant_id=15`, `new_customer_id=6`, `applied_change_id=1`.
- Người cũ `E2E Family Mới`: participant `15`, `valid_until=25/09/2026 21:54:08+07`, không còn hiệu lực.
- Người nhận `E2E Người Nhận Chuyển Nhượng`: customer `6`, hội viên mới `HV-0003`, participant `18`, hiệu lực đúng cùng thời điểm `21:54:08+07`.
- Ba người còn lại `E2E Hội Viên A`, `E2E Hội Viên B`, `E2E Family`: vẫn hoạt động, không đổi thời hạn.
- Phụ lục `HD-00012/PL01`: `completed`, ký giấy lúc `21:53:57+07`, phí `150000.00`, hoàn tất lúc `21:54:08+07`.
- `membership_changes.id=1`: lưu old participant `15`, new participant `18`, phí và lý do trong lịch sử.

## Kiểm tra tự động sau sửa

- Backend tập trung: 72 PASS, 0 FAIL, 0 ERROR, 0 SKIP.
- Backend toàn bộ trên PostgreSQL thật: 756 PASS, 0 FAIL, 0 ERROR, 0 SKIP.
- Frontend: `tsc` sạch, `eslint` sạch, `next build` thành công.

## Bằng chứng ảnh

1. [Form chuyển nhượng](evidence/transfer-25-09/01-form-chuyen-nhuong.png)
2. [Yêu cầu đã gửi](evidence/transfer-25-09/02-yeu-cau-da-gui.png)
3. [Chi tiết chờ duyệt](evidence/transfer-25-09/03-chi-tiet-cho-duyet.png)
4. [Đã duyệt và có nút áp dụng](evidence/transfer-25-09/04-da-duyet-co-ap-dung.png)
5. [Chặn người nhận đang có gói](evidence/transfer-25-09/05-chan-nguoi-nhan-dang-co-goi.png)
6. [Chặn áp dụng khi chưa ký phụ lục](evidence/transfer-25-09/06-chan-ap-dung-khi-chua-ky.png)
7. [Người sử dụng sau chuyển nhượng](evidence/transfer-25-09/07-nguoi-su-dung-sau-chuyen-nhuong.png)
8. [Yêu cầu và phụ lục đã áp dụng](evidence/transfer-25-09/08-yeu-cau-phu-luc-da-ap-dung.png)
9. [Kết quả cuối không còn cảnh báo P05 sai](evidence/transfer-25-09/09-hoan-tat-khong-canh-bao-p05.png)

## Lỗi phát hiện và đã sửa trong lượt test

1. `allowedActions.apply` luôn trả `false/NOT_IMPLEMENTED` dù handler chuyển nhượng đã đăng ký. Đã lấy khả năng áp dụng từ chính danh sách `ChangeRequestApplyHandler`.
2. Phụ lục giữ trạng thái cũ sau khi duyệt cho tới lúc tải lại trang. Đã invalidation query `phu-luc` sau duyệt, huỷ và áp dụng.
3. Preview luôn báo thiếu P05. Đã trả `impactPolicyBlocked=false` cho chuyển nhượng khi policy tenant đã cấu hình.

## Giới hạn chưa có dữ liệu để chứng minh bằng UI

Ca này không có thẻ/QR, booking, check-in hoặc sổ lượt trước chuyển nhượng:

- `access_tokens`: người cũ 0, người mới 0.
- `bookings`: người cũ 0, người mới 0.
- `access_visits`: người cũ 0, người mới 0.
- `usage_ledger` của gói: 0.

Vì vậy code path thu hồi token và giữ lịch sử đã có unit test, nhưng lượt UI này không được đánh dấu là bằng chứng dữ liệu cho bốn hành vi đó. Cần một fixture riêng có token, booking tương lai và lượt đã dùng trước khi chuyển để nghiệm thu phần này.
