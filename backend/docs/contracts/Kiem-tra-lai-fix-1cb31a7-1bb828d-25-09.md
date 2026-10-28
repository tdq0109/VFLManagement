# Kiểm tra lại các fix BE 1cb31a7 / FE 1bb828d

Ngày kiểm: 25/09/2026  
Người kiểm: Codex, thao tác trực tiếp trên UI localhost và đối chiếu PostgreSQL local.

## 1. Kết luận

| Hạng mục | Kết quả | Bằng chứng chính |
| --- | --- | --- |
| F-01 `RECONCILIATION_VIEW` | **FAIL** | ADMIN đã có grant thật nhưng `/doi-soat` vẫn đòi `SETTINGS_MANAGE` |
| F-02 form chọn khách hàng | **PASS** | Chọn được khách chưa có hồ sơ; `HD-00008` sinh `HV-0001` và `MEM-000009` |
| F-03 deep-link sang đúng gói | **PASS** | Link từ hợp đồng mở đúng hội viên, tab Gói và `MEM-000009` |
| F-04 ngày bắt đầu tương lai | **PASS** | `HD-00009` sinh `MEM-000010` trạng thái `scheduled`, bắt đầu 26/09/2026 |
| F-05 response có `updatedAt` | **PASS** | UI cho gửi và backend tạo thành công yêu cầu gia hạn cho `MEM-000004` |
| F-06 retry đóng hợp đồng | **PASS** | Retry `MEM-000009` thành công; `HD-00008` chuyển `completed` |
| TYPE-05 loại hợp đồng | **MỘT PHẦN / LỖI CHẶN** | Selector có 4 loại và DB lưu được `upgrade`, nhưng `renew`/`extension` lặp `QUOTE_CHANGED` |

Tổng: **5 PASS, 1 FAIL, 1 MỘT PHẦN**. Chưa thể ký nghiệm thu toàn bộ các fix.

## 2. Môi trường và kiểm thử tự động

- Backend: commit `1cb31a7`.
- Frontend: commit `1bb828d`.
- CSDL UI E2E: PostgreSQL local, `localhost:55434`, Flyway đến V16.
- CSDL integration test: PostgreSQL local, `localhost:55432`.
- Tài khoản UI: `sysadmin`, vai trò ADMIN.
- Backend: `703` test, `0` failure, `0` error, `0` skip.
- Frontend: `tsc --noEmit`, `eslint .`, `next build` đều thành công.
- Ảnh evidence đã được chụp và phát trực tiếp trong phiên Codex cho từng luồng chính.

## 3. Chi tiết từng finding

### F-01 - FAIL: màn đối soát vẫn kiểm mã quyền cũ

Đã chạy `tools/grant_reconciliation_view.sql` cho tenant 1, đăng xuất rồi đăng nhập lại. DB xác nhận:

```text
ADMIN | RECONCILIATION_VIEW
```

Nhưng `/doi-soat` vẫn hiện: `Cần quyền quản lý cấu hình đơn vị`; menu Đối soát cũng không xuất hiện.

Frontend chưa được đổi sang mã mới:

- `src/features/doi-soat/DoiSoatScreen.tsx:138` kiểm `SETTINGS_MANAGE`.
- `src/components/shell/navigation.ts:87` kiểm `SETTINGS_MANAGE`.
- `src/features/doi-soat/api.ts` và `src/app/(app)/doi-soat/page.tsx` vẫn mô tả mã cũ.

Đề nghị: dùng `RECONCILIATION_VIEW` thống nhất ở guard màn, navigation và nội dung thông báo.

### F-02 - PASS: form dùng customer

Trên UI chọn được `E2E Khách Chưa Có Hội Viên · 0909250001`. Luồng hoàn chỉnh đã tạo:

```text
HD-00008 -> HV-0001 -> MEM-000009
```

Điều này chứng minh khách chưa có hồ sơ hội viên vẫn lập hợp đồng được và hồ sơ được sinh từ hợp đồng.

### F-03 - PASS: deep-link đúng hội viên và đúng gói

Từ chi tiết `HD-00008`, link có dạng:

```text
/hoi-vien?hoiVien=4&goi=9
```

UI tự mở drawer đúng hội viên, chuyển sang tab Gói và chọn đúng `MEM-000009`.

### F-04 - PASS: ngày bắt đầu tương lai

Thiết lập test P02 được chuyển từ `ACTIVATION_TIME` sang `REQUESTED_DATE` để kiểm đường scheduled.

Thao tác UI: lập hợp đồng ngày bắt đầu `26/09/2026`, chốt bán, ghi đủ tiền, xác minh. Kết quả UI hiển thị gói `scheduled` và cảnh báo hôm nay khách chưa vào cửa được.

Đối chiếu DB:

```text
contract       HD-00009
contract_type  new
contract_state completed
requested_at   2026-09-26 00:00:00+07
membership     MEM-000010
member_state   scheduled
valid_from     2026-09-26 00:00:00+07
valid_until    2026-10-26 00:00:00+07
scheduled_at   2026-09-26 00:00:00+07
```

Lưu ý UX: khi P02 là `ACTIVATION_TIME`, form vẫn nói ngày bắt đầu là bắt buộc nhưng backend ghi block `START_DATE`. Cần thống nhất form với chính sách đang áp dụng.

### F-05 - PASS: `updatedAt` dùng được trên UI

Mở `MEM-000004` -> Yêu cầu -> Tạo yêu cầu -> Gia hạn thời gian. Không còn cảnh báo thiếu `updatedAt`; sau khi nhập thời hạn và lý do, nút Gửi được bật.

Backend tạo thành công yêu cầu với lý do:

```text
UI E2E kiểm tra updatedAt sau F-05
```

Trạng thái hiển thị: `Đã gửi`.

### F-06 - PASS: retry kích hoạt hoàn tất hợp đồng

`MEM-000009` ban đầu mắc `START_DATE`. Sau khi đổi P02 sang `REQUESTED_DATE` và bấm `Thử kích hoạt lại`:

```text
HD-00008   completed
MEM-000009 active
```

Danh sách và chi tiết hợp đồng cùng cập nhật sang `Hoàn tất`.

### TYPE-05 - MỘT PHẦN: selector đúng, bộ tính lại sai loại

UI có đủ bốn lựa chọn: `new`, `renew`, `upgrade`, `extension`.

DB chứng minh loại được ghi khi request đi qua:

```text
HD-00010 | upgrade | draft
```

Tuy nhiên, thao tác bình thường với `renew` và `extension` đều nhận HTTP 409 liên tiếp:

```text
QUOTE_CHANGED: Giá đã thay đổi so với lần xem trước. Xem lại bảng giá rồi lưu.
```

Nguyên nhân đã đối chiếu trong mã:

- Preview dùng đúng `ContractType.from(req.contractType())` tại `ContractPricingService.java:99`.
- Create/re-price lại hard-code `ContractType.NEW` tại `OrderService.java:399` và `OrderService.java:405`.

Do fingerprint có chứa loại hợp đồng, preview loại khác `new` không thể khớp create. `HD-00010` được tạo khi click rơi vào cửa sổ preview cũ của `new`; đây là race condition, không phải luồng hợp lệ.

Đề nghị:

1. Parse `req.getContractType()` một lần trong `OrderService` và dùng cùng giá trị cho `promotionEligibility.doc(...)` lẫn `ContractPricing.Request`.
2. Thêm integration test preview -> create cho cả bốn loại hợp đồng.
3. Thêm test FE bảo đảm nút Lưu không thể gửi digest cũ khi đổi loại đang refetch.

## 4. Dữ liệu phát sinh trong DB UI E2E

- `HD-00008`, `HV-0001`, `MEM-000009`: luồng khách chưa có hội viên và retry.
- `HD-00009`, `MEM-000010`: luồng ngày bắt đầu tương lai, gói scheduled.
- `HD-00010`: draft loại `upgrade`, tạo trong lúc kiểm race condition.
- Một yêu cầu gia hạn trạng thái `submitted` cho `MEM-000004`.
- Setting tenant 1 `membership.activation.startDateRule` hiện là `REQUESTED_DATE`.

Không xoá dữ liệu trên để giữ bằng chứng truy vết.

## 5. Kết luận nghiệm thu

Không nên ghi “Fixed 6 of 8” là đã xác nhận xong. Hai việc cần sửa trước vòng kiểm tiếp theo:

1. Đổi toàn bộ FE đối soát sang `RECONCILIATION_VIEW`.
2. Bỏ hard-code `ContractType.NEW` trong đường create/re-price và thêm ma trận test bốn loại hợp đồng.
