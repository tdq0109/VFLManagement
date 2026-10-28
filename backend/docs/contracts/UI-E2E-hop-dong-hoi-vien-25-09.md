# Kiểm thử UI E2E hợp đồng → hội viên — 25/09/2026

## Môi trường

- BE: `91729b5`; FE: `66ffb30`.
- PostgreSQL 18.6 riêng cho lượt test, cổng 55434; Flyway V0–V14.
- Tài khoản: `sysadmin`, vai trò ADMIN, 44/44 permission từ catalog.
- Fixture có tiền tố `E2E-2509`; product readiness đang enforced; P02 đã cấu hình.
- Evidence ảnh được chụp trực tiếp trong phiên Codex theo mã `ENV-*`, `HD-*`, `TYPE-*`.

## Tổng kết

- 20 tiêu chí: **12 PASS · 7 FAIL · 1 FAIL MỘT PHẦN**.
- Tạo 7 hợp đồng `HD-00001`…`HD-00007`, 8 gói `MEM-000001`…`MEM-000008`.
- Đối soát cuối: 0 phiếu confirmed thiếu allocation; 0 gói active thiếu entitlement.
- Còn đúng 1 bất thường do ca retry: HD-00006 chưa completed trong khi MEM-000007 đã active.

## Kết quả

| Mã | Luồng | Kết quả | Evidence / đối chiếu |
|---|---|---|---|
| ENV-01 | Đăng nhập và menu theo grant | PASS | Ảnh ENV-01; sidebar có Hợp đồng và Hội viên |
| ENV-02 | Baseline đối soát | FAIL | Sysadmin có 44/44 quyền catalog nhưng UI từ chối vì `SETTINGS_MANAGE` không tồn tại trong catalog V14; ảnh ENV-02 |
| HD-01 | Khách chưa có hồ sơ → hợp đồng → hội viên | FAIL | Form chỉ tìm hồ sơ hội viên; số `0909250001` của khách chưa có hồ sơ không xuất hiện. Ảnh HD-01 |
| HD-02 | Hội viên cũ mua thêm gói | PASS | HD-00001 sinh MEM-000001 `active`; UI Hội viên hiển thị gói, 1 quyền lợi, 1 người dùng, thu 100%. Ảnh HD-02 |
| HD-03 | Thu một phần | PASS | HD-00002: xác minh phiếu 400.000/1.000.000, còn 600.000, `workflow_status=awaiting_payment`, chưa sinh membership. Ảnh HD-03 |
| HD-04 | Thu nhiều lần đến đủ | PASS | Thêm phiếu 600.000 rồi xác minh: HD-00002 `completed`, sinh đúng MEM-000002 `active`, 1 entitlement. Ảnh HD-04 |
| HD-06 | Immediate start | PASS | MEM-000001 kích hoạt ngay 25/09/2026 07:40, hết hạn 25/10/2026 07:40. Ảnh HD-06 |
| HD-07 | Future start | FAIL | Nhập 26/09/2026 trên form, nhưng HD-00005 sinh MEM-000006 `active` ngay 25/09; `scheduled_activation_at` rỗng. Ảnh HD-07a/HD-07b |
| HD-10 | Retry activation | FAIL MỘT PHẦN | HD-00006 bị chặn đúng với `MEMBER_ACTIVE`; sau khi mở khoá và bấm Thử kích hoạt lại, MEM-000007 thành `active` nhưng hợp đồng vẫn `signed`, nút Hoàn tất bị khoá. Ảnh HD-10a/HD-10b |
| HD-11 | Quantity = 2 | PASS | HD-00003 hoàn tất, dòng SL=2 sinh đúng MEM-000003 và MEM-000004; mỗi gói 1 participant, 1 entitlement. Ảnh HD-11 |
| HD-12 | Family | PASS | HD-00004 sinh đúng 1 gói MEM-000005 `active`, sức chứa 4, quota `shared`, ban đầu 1 người sử dụng và 1 entitlement. Ảnh HD-12a/HD-12b |
| HD-15 | Vượt trần giảm | PASS | Giảm dòng 200.000 + giảm hợp đồng 200.000 trên base 1.000.000 bị preview chặn ở 400.000 > 30%; nút Lưu bị khoá. Ảnh HD-15 |
| HD-16 | Product readiness | PASS | Fixture thiếu `plan_benefits` vẫn thấy trong dropdown nhưng preview từ chối rõ lý do và khoá Lưu báo giá. Ảnh HD-16 |
| HD-18 | Replay | PASS | Nhánh thua của hai lệnh đồng thời nhận đúng toast “đã xác nhận trước đó — không cấp thêm gói nào” |
| HD-19 | Confirm đồng thời | PASS | Hai tab cùng xác nhận HD-00007; cả hai request hoàn tất, một nhánh cấp mới, một nhánh replay; DB chỉ có 1 payment và 1 membership MEM-000008. Ảnh HD-19a/HD-19b |
| TYPE-01 | `new` | PASS | HD-00001: `contract_type=new`, `workflow_status=completed`; DB giữ `status=signed` là trạng thái pháp lý |
| TYPE-02 | `renew` | FAIL | Không có nút/form gia hạn trong UI; hook `useRenewMembership` không được màn nào sử dụng |
| TYPE-03 | `extension` | FAIL | Chỉ có form “Yêu cầu thay đổi” ở gói, nhưng nút Gửi bị khoá vì API chi tiết thiếu `updatedAt`; không tạo hợp đồng extension. Ảnh TYPE-03/04 |
| TYPE-04 | `upgrade` | FAIL | Cùng form yêu cầu thay đổi, không phải form hợp đồng; hiện không gửi được vì thiếu `updatedAt`. Ảnh TYPE-03/04 |
| TYPE-05 | Lưu đúng loại | FAIL | Form hợp đồng không có bộ chọn loại; FE gửi `saleType='new'`, BE lưu cứng `contractType='new'`; HD-00001…00007 đều là `new` |

## Findings

### F-01 — Thiếu quyền vận hành màn Đối soát

`DoiSoatScreen` và navigation đòi quyền tenant `SETTINGS_MANAGE`, nhưng V0–V14 không khai mã
quyền này. Tài khoản ADMIN giữ toàn bộ 44 quyền vẫn không thấy menu và vào URL trực tiếp bị từ
chối. Điều này làm tiêu chí dashboard mới chỉ đạt ở service/view, chưa đạt bằng UI vận hành.

### F-02 — Không thể lập hợp đồng đầu tiên cho khách chưa là hội viên

Ô khách hàng trên form hợp đồng gọi danh sách hội viên. Khách fixture `E2E-2509-NEW` tồn tại trong
`customers` nhưng chưa có hồ sơ hội viên, tìm bằng số `0909250001` không có kết quả. Vì UI tạo hội
viên thủ công đã bị gỡ, hiện không có đường UI để bán hợp đồng đầu tiên và sinh hội viên mới.

### Ghi chú mô hình trạng thái HD-00001

`contracts.status = signed` là trạng thái chứng từ pháp lý; `workflow_status = completed` là trạng
thái xử lý. Đây không phải lệch UI. `completed_at` đã được ghi; order `confirmed`; allocation đã xác
minh là 1.000.000; MEM-000001 có 1 participant và 1 entitlement.

### F-03 — Deep-link từ hợp đồng sang gói không mở đúng gói

Liên kết `MEM-*` trong chi tiết hợp đồng điều hướng tới `/hoi-vien?goi=<id>`, nhưng màn Hội viên chỉ
mở danh sách, không tự mở hồ sơ/gói tương ứng. Để chụp HD-02 và HD-12 phải chọn lại hội viên rồi
chuyển sang tab Gói bằng tay.

### F-04 — Ngày bắt đầu trên form không đi vào luồng tạo/kích hoạt

Form nhận và hiển thị ngày bắt đầu 26/09/2026, nhưng HD-00005 không lưu ngày này trong snapshot và
khi thu đủ đã kích hoạt MEM-000006 ngay 25/09/2026. DB cho thấy `status=active`,
`scheduled_activation_at IS NULL`, `valid_from=activated_at`. Ca future start vì vậy chưa dùng được
từ UI dù backend đã có trạng thái `scheduled`.

### F-05 — Mọi yêu cầu thay đổi gói đang bị khoá ở UI

Tab Yêu cầu có các loại gia hạn thời gian và nâng cấp, nhưng hiển thị “API chi tiết gói chưa trả
updatedAt để kiểm tra dữ liệu cũ” và luôn khoá nút Gửi. Đây là luồng thay đổi gói, không sinh hợp
đồng có `contract_type=extension|upgrade`. Luồng renew có API/hook nhưng không có điểm gọi trên UI.

### F-06 — Retry kích hoạt không hoàn tất lại hợp đồng

HD-00006 được dựng với hồ sơ hội viên tạm `blocked`: xác minh thu đủ tạo MEM-000007 `pending` và
trả lý do `MEMBER_ACTIVE` đúng. Sau khi trả hồ sơ về `active`, nút Thử kích hoạt lại đổi gói sang
`active` và xoá block trong DB, nhưng contract vẫn `workflow_status=signed`, `completed_at` rỗng.
Mở lại hợp đồng cho trạng thái “Đã ký”; nút “Hoàn tất hợp đồng” bị khoá với lý do “Chưa có ngày
bắt đầu hiệu lực” do F-04. Trong drawer Hội viên ngay sau retry còn có trạng thái cache mâu thuẫn:
hàng gói/cảnh báo vẫn pending trong khi phần chi tiết đã active.
