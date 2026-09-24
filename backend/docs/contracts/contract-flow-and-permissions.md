# Hướng dẫn flow hợp đồng và phân quyền

**Cập nhật:** 2026-09-24  
**BE tham chiếu:** `785a106`  
**FE tham chiếu:** `58aeb42`

Tài liệu mô tả cấu hình đang chạy của màn Hợp đồng (`/ban-hang/hop-dong`, `/api/v1/contracts`) và màn Tài khoản (`/tai-khoan`, `/api/v1/accounts`).

## 1. Nguyên tắc trung tâm

### 1.1. Quyền đến từ grant, không đến từ tên vai trò

Nguồn sự thật là quan hệ dữ liệu:

```text
users
  -> tenant_user_roles hoặc user_branch_roles
  -> app_roles
  -> app_role_permissions
  -> permissions.code
```

Không có đặc quyền ngầm cho `ADMIN` trong `PermissionEvaluator`. Vai trò tên `ADMIN` chỉ làm được việc mà các dòng trong `app_role_permissions` cho phép.

Ngoại lệ tạm thời: một số service cũ, đặc biệt `RoleService`, vẫn dùng `hasRole('ADMIN')` để làm đường mồi grant ban đầu. Không dùng mẫu này cho endpoint mới.

### 1.2. Phạm vi đến từ nơi gán vai trò

| Bảng gán vai trò | Phạm vi hiệu lực |
| --- | --- |
| `tenant_user_roles` | Toàn tenant |
| `user_branch_roles` | Chỉ CLB trong dòng gán |

Quyền tại CLB A không cho thao tác tại CLB B. Quản lý tài khoản là nghiệp vụ cấp tenant, nên backend gọi `requirePermission(..., null)` và chỉ chấp nhận grant cấp tenant.

**Lưu ý:** nếu cùng một mã vai trò xuất hiện trong `user_branch_roles`, evaluator loại mã đó khỏi tập vai trò cấp tenant. Không nên gán cùng một role code đồng thời ở cả hai bảng. Muốn quyền toàn tenant, giữ dòng trong `tenant_user_roles` và bỏ các dòng CLB của role đó.

### 1.3. Frontend chỉ là lớp UX

Sau khi đăng nhập, backend trả:

- `permissions`: hiện tại là hợp phẳng permission của cả role tenant và role CLB.
- `branchPermissions`: map `branchId -> permission codes`.
- `roles`: nhãn vai trò để hiển thị, không phải nguồn phân quyền.

FE dùng `coQuyenTaiClb(user, code, locationId)` để ẩn hoặc hiện menu và nút. Hàm này đang xem `permissions` như grant cấp tenant, vì vậy grant chỉ có tại một CLB có thể làm UI hiện rộng hơn phạm vi thật. Backend vẫn kiểm lại đúng CLB và trả 403. Không được coi việc ẩn nút là cơ chế bảo mật.

`branchPermissions` và `GET /api/v1/auth/me/grants` có nguồn gốc grant rõ hơn. Nên tách `tenantPermissions` khỏi hợp phẳng hiện tại để UX khớp hoàn toàn với backend.

## 2. Flow đăng nhập và nạp quyền

```text
POST /api/auth/login
  -> nạp tenant_user_roles
  -> nạp user_branch_roles
  -> nạp role -> permission từ app_role_permissions
  -> tạo TenantUserPrincipal
  -> ghi roles, permissions, branchRoles vào JWT
  -> trả permissions + branchPermissions cho FE
  -> SessionProvider giữ UserProfile
  -> menu/nút dùng grant để hiển thị
```

Sau khi đổi vai trò hoặc grant của tài khoản đang đăng nhập, cần đăng nhập lại hoặc làm mới token để principal/JWT nhận dữ liệu mới.

Xem grant của phiên hiện tại:

```http
GET /api/v1/auth/me/grants
```

Mỗi grant trả kèm `permission`, `scope`, `branchId` và `role` đã cấp nó.

## 3. Flow hợp đồng

### 3.1. Máy trạng thái

```text
draft
  | confirm-sale
  v
awaiting_payment
  | issue (chỉ khi đã thu đủ)
  v
issued
  | sign
  v
signed
  | complete
  v
completed
```

Đường hủy:

```text
draft ------------> void
awaiting_payment --> void
```

Không có các cạnh `draft -> completed`, sửa sau khi chốt bán, hoặc hủy đơn giản sau khi phát hành.

Frontend hiển thị `cho-xac-minh` khi workflow vẫn là `awaiting_payment` nhưng có phiếu thu `pending`. Đây là trạng thái suy ra, không có cột riêng trong DB.

### 3.2. Luồng tạo và tính giá

1. FE gọi `POST /api/v1/contracts/preview` để tính giá.
2. Backend kiểm phiên bản giá còn hiệu lực, đúng tenant và CLB.
3. Giảm dòng và giảm cấp hợp đồng được cộng chung, không vượt trần 30%.
4. Giá niêm yết đã gồm thuế là base tính trần.
5. Mỗi hợp đồng chỉ có một nguồn giảm: `none`, `program` hoặc `manual`.
6. FE gửi `quoteDigest`; backend tính lại và trả `QUOTE_CHANGED` nếu dữ liệu lệch.
7. Tạo `orders`, `order_items`, `contract_discounts` và `contracts` trong cùng transaction.
8. `Idempotency-Key` cùng nội dung trả lại hợp đồng cũ; cùng khóa khác nội dung trả `IDEMPOTENCY_CONFLICT`.

| Thao tác | Quyền | Phạm vi |
| --- | --- | --- |
| Preview, tạo hợp đồng | `ORDER_CREATE` hoặc `SALES_WRITE` | CLB bán |
| Xem, chọn khuyến mãi | `PROMOTION_READ`, `PROMOTION_APPLY` | CLB bán |
| Nhập giảm tay | `CONTRACT_DISCOUNT_MANUAL` | CLB bán |
| Quản lý khuyến mãi | `PROMOTION_MANAGE` | Theo endpoint quản lý |
| Đặt giá sàn | `PRODUCT_SET_FLOOR` | CLB hoặc tenant theo grant |

### 3.3. Chuyển trạng thái

| Đích FE | Lệnh BE | Quyền | Điều kiện chính |
| --- | --- | --- | --- |
| `cho-thu-tien` | `confirm-sale` | `ORDER_CREATE` | Từ `draft`; khóa nội dung |
| `da-phat-hanh` | `issue` | `PAYMENT_CONFIRM` | Từ `awaiting_payment`; đã thu đủ |
| `da-ky` | `sign` | `SALES_WRITE` | Từ `issued` |
| `dang-hieu-luc` | `complete` | `MEMBER_MANAGE` | Từ `signed`; cấp gói |
| `da-huy` | `void` | `SALES_WRITE` | Trước phát hành; có lý do; chưa có tiền xác minh |
| Sửa báo giá | `update` | `ORDER_CREATE` | Chỉ khi còn `draft` |

`allowedActions` chỉ cho FE biết hành động nào hợp lệ theo máy trạng thái. Nó không thay thế kiểm tra permission.

### 3.4. Thanh toán và Won

**Quyết định nghiệp vụ:** hội viên và gói hội viên chỉ được sinh từ luồng hợp đồng. Không tạo hồ sơ hội viên thủ công và không cấp gói trực tiếp từ đơn hàng trên màn Hội viên.

```text
POST /contracts/{id}/thanh-toan
  -> cần PAYMENT_COLLECT tại CLB bán
  -> tạo receipt status=pending

POST /contracts/{id}/confirm-payment
  -> cần PAYMENT_CONFIRM tại CLB bán
  -> xác nhận tất cả receipt pending
  -> khoản dương đầu tiên: Lead -> Won
  -> chưa thu đủ: giữ awaiting_payment, chưa cấp gói
  -> thu đủ: cấp membership, contract -> completed
```

Mốc Won hiện tại là **khoản thu dương đầu tiên đã được xác minh**.

Sale/PT được xác nhận tiền bằng grant dữ liệu, không có nhánh `if role == ...`. Muốn tách nhiệm người thu và người xác minh, thu hồi `PAYMENT_CONFIRM` khỏi role Sale/PT.

## 4. Quyền màn Tài khoản

| Quyền | Cho phép |
| --- | --- |
| `ACCOUNT_VIEW` | Xem danh sách, chi tiết và danh sách vai trò |
| `ACCOUNT_MANAGE` | Tạo tài khoản, bật/khóa, đặt lại mật khẩu |
| `ACCOUNT_ROLE_ASSIGN` | Gán vai trò cấp tenant và CLB |

Các quyền này phải ở cấp tenant. Grant chỉ tại một CLB không mở được màn và backend trả 403.

- Tạo tài khoản không kèm vai trò: cần `ACCOUNT_MANAGE`.
- Tạo có kèm vai trò: cần thêm `ACCOUNT_ROLE_ASSIGN`.
- Thay vai trò là replace toàn bộ, không phải cộng thêm.
- Không tự khóa: `SELF_LOCKOUT`.
- Không tự đổi vai trò: `SELF_ROLE_CHANGE`.
- Nhân viên, vai trò và CLB phải thuộc tenant hiện tại.
- Tài khoản tenant khác trả 404 để không lộ sự tồn tại.
- `DELETE /accounts/{id}` chỉ khóa, không xóa lịch sử audit.

## 5. Ma trận endpoint

### 5.1. Hợp đồng

| Endpoint | Permission |
| --- | --- |
| `GET /api/v1/contracts` | `ORDER_CREATE` hoặc `SALES_WRITE`, lọc theo phạm vi |
| `GET /api/v1/contracts/{id}` | `ORDER_CREATE` hoặc `SALES_WRITE` tại CLB |
| `POST /api/v1/contracts/preview` | `ORDER_CREATE` hoặc `SALES_WRITE` tại CLB |
| `POST /api/v1/contracts` | `ORDER_CREATE`; quyền nguồn giảm kiểm riêng |
| `POST /api/v1/contracts/{id}/transition` | Theo bảng mục 3.3 |
| `POST /api/v1/contracts/{id}/thanh-toan` | `PAYMENT_COLLECT` tại CLB |
| `POST /api/v1/contracts/{id}/confirm-payment` | `PAYMENT_CONFIRM` tại CLB |

Dữ liệu tài chính chỉ hiện khi có một trong: `FINANCE_WRITE`, `MEMBER_FINANCE_READ`, `PAYMENT_COLLECT`, `PAYMENT_CONFIRM`.

### 5.2. Tài khoản

| Endpoint | Permission cấp tenant |
| --- | --- |
| `GET /api/v1/accounts` | `ACCOUNT_VIEW` |
| `GET /api/v1/accounts/vai-tro` | `ACCOUNT_VIEW` |
| `GET /api/v1/accounts/{id}` | `ACCOUNT_VIEW` |
| `POST /api/v1/accounts` | `ACCOUNT_MANAGE`; thêm `ACCOUNT_ROLE_ASSIGN` nếu gán role |
| `PATCH /api/v1/accounts/{id}/vai-tro` | `ACCOUNT_ROLE_ASSIGN` |
| `PATCH /api/v1/accounts/{id}/trang-thai` | `ACCOUNT_MANAGE` |
| `POST /api/v1/accounts/{id}/mat-khau` | `ACCOUNT_MANAGE` |
| `DELETE /api/v1/accounts/{id}` | `ACCOUNT_MANAGE` |

## 6. Grant mẫu và DB local

Migration V7/V10 chỉ tạo catalog permission, không tự cấp quyền. Grant mẫu nằm tại `tools/demo_role_grants.sql`.

```powershell
psql -h localhost -p 55433 -U crm_local -d crm_local `
  -v tenant=1 -f tools/demo_role_grants.sql
```

DB local tenant `1` hiện có:

| Role | Phạm vi hoặc mục đích |
| --- | --- |
| `ADMIN` | Tenant; đầy đủ `ACCOUNT_*`, hợp đồng, thanh toán, sản phẩm, hội viên |
| `staff` | Role test của `e2e_contract_sale` tại `E2E-CT-QA` |
| `e2e_account_view` | Tenant; chỉ `ACCOUNT_VIEW` |
| `e2e_account_manage` | Tenant; `ACCOUNT_VIEW` + `ACCOUNT_MANAGE` |
| `e2e_account_assign` | Tenant; `ACCOUNT_VIEW` + `ACCOUNT_ROLE_ASSIGN` |

`staff` local là fixture kiểm thử và có quyền rộng hơn grant mẫu, gồm `CONTRACT_DISCOUNT_MANUAL`, `PRODUCT_SET_FLOOR` và `SALES_WRITE`. Không sao chép ma trận local này sang production như policy mặc định.

## 7. Tài khoản kiểm thử khuyến nghị

### 7.1. Màn Tài khoản

| Actor | Grant |
| --- | --- |
| Viewer | `ACCOUNT_VIEW` |
| Manager | `ACCOUNT_VIEW`, `ACCOUNT_MANAGE` |
| Role assigner | `ACCOUNT_VIEW`, `ACCOUNT_ROLE_ASSIGN` |
| Full account admin | Cả ba `ACCOUNT_*` |

Cần kiểm: Viewer chỉ đọc; Manager không gán role; Role assigner không tạo/khóa; grant tại một CLB bị từ chối; dữ liệu chéo tenant bị từ chối; tự khóa và tự đổi role bị từ chối.

### 7.2. Màn Hợp đồng

| Actor | Grant tối thiểu |
| --- | --- |
| Sale lập hợp đồng | `ORDER_CREATE`, `PRODUCT_VIEW` |
| Sale dùng khuyến mãi | Thêm `PROMOTION_READ`, `PROMOTION_APPLY` |
| Quản lý giảm tay | Thêm `CONTRACT_DISCOUNT_MANUAL` |
| Người ghi phiếu | `PAYMENT_COLLECT` |
| Người xác minh | `PAYMENT_CONFIRM` |
| Người ký hoặc hủy | `SALES_WRITE` |
| Người cấp gói | `MEMBER_MANAGE` |

Mỗi actor cần hai biến thể: grant đúng CLB phải thành công; cùng grant ở CLB khác phải nhận 403.

## 8. SQL đối soát

```sql
-- Role đang cầm quyền gì
SELECT r.code AS role,
       string_agg(p.code, ', ' ORDER BY p.code) AS permissions
FROM app_role_permissions arp
JOIN app_roles r ON r.id = arp.role_id
JOIN permissions p ON p.id = arp.permission_id
WHERE arp.tenant_id = 1
GROUP BY r.code
ORDER BY r.code;

-- Scope của từng tài khoản
SELECT u.login, r.code AS role,
       CASE WHEN count(ubr.branch_id) = 0 THEN 'TENANT'
            ELSE 'BRANCH: ' || string_agg(DISTINCT b.code, ',') END AS scope
FROM users u
JOIN tenant_user_roles tur
  ON tur.user_id = u.id AND tur.tenant_id = u.tenant_id
JOIN app_roles r ON r.id = tur.role_id
LEFT JOIN user_branch_roles ubr
  ON ubr.user_id = u.id AND ubr.role_id = r.id
LEFT JOIN branches b ON b.id = ubr.branch_id
WHERE u.tenant_id = 1
GROUP BY u.login, r.code
ORDER BY u.login, r.code;
```

## 9. Giới hạn và nợ kỹ thuật

1. `permissions` đang hợp phẳng quyền tenant và CLB, nên FE có thể hiện thừa menu/nút; backend vẫn chặn đúng scope.
2. Vào thẳng URL Hợp đồng khi thiếu quyền vẫn có thể thấy khung màn; FE chưa có trang từ chối rõ như `/tai-khoan`.
3. FE còn `ROLE_RANK`, `Can` và `CAPABILITIES` ở một số màn cũ. Đây chỉ là logic hiển thị.
4. `RoleService` và một số service cũ vẫn có `hasRole('ADMIN')`.
5. Các bảng tài khoản/vai trò không có RLS; cách ly tenant nằm trong code Java và test hồi quy.
6. `tam-dung` chưa có workflow backend; không ánh xạ thành `void`.
7. Hủy sau phát hành/đã thu tiền và phụ lục gia hạn cần luồng chứng từ riêng.

## 10. Nguồn code chính

Backend:

- `security/authorization/PermissionEvaluator.java`
- `service/auth/AuthService.java`
- `service/sales/contract/ContractWorkflow.java`
- `service/sales/contract/HopDongCommandService.java`
- `service/sales/contract/ContractPaymentConfirmationService.java`
- `service/admin/TaiKhoanService.java`
- `tools/demo_role_grants.sql`

Frontend:

- `src/lib/auth/capabilities.ts`
- `src/components/shell/navigation.ts`
- `src/features/hop-dong/HopDongScreen.tsx`
- `src/features/hop-dong/hop-dong.ts`
- `src/features/tai-khoan/TaiKhoanScreen.tsx`

## 11. Nhật ký kiểm thử UI

Mỗi lượt kiểm thử giao diện phải ghi lại: actor, dữ liệu kiểm thử, các bước đã thao tác, kết quả nhìn thấy trên UI, kết quả đối soát DB/API và phần chưa kiểm được. Không dùng kết quả `build`, `tsc` hoặc test backend để thay cho bằng chứng UI.

### 2026-09-24 — Hoàn tất hợp đồng và cấp gói hội viên

**Actor:** `sysadmin`  
**Hợp đồng:** `HD-00022`  
**Khách hàng:** `E2E Contract Customer` (`0999000001`)  
**Sản phẩm:** `E2E Family 4 người v1`

Luồng đã thao tác trên UI:

1. Mở chi tiết `HD-00022` và kiểm tổng tiền `16.000.000`, giảm `4.000.000`, còn phải thu `16.000.000`.
2. Chốt bán hợp đồng.
3. Ghi phiếu thu `16.000.000`.
4. Xác nhận thanh toán.
5. Kiểm hợp đồng chuyển sang `completed`/“Đang hiệu lực”.
6. Mở màn Hội viên và kiểm hồ sơ `E2E-CT-MEM` cùng gói `MEM-000004` được tạo.

Kết quả đối soát:

- Payment `6` ở trạng thái `confirmed`, số tiền `16.000.000`.
- Hội viên `E2E-CT-MEM` được tạo và đang hoạt động.
- Gói `MEM-000004` được tạo ở trạng thái `pending`/“Chờ kích hoạt”.
- Gói có một người sử dụng là `E2E Contract Customer`, được dùng tại `E2E Contract QA`, tối đa 4 người, quota `shared`.
- Luồng **Done hợp đồng -> tạo hội viên -> cấp gói**: **PASS**.
- Luồng kích hoạt gói: **CHƯA THỂ HOÀN TẤT**, vì ba chính sách P02 chưa được cấu hình.

### 2026-09-24 — Kiểm lại tỷ lệ thanh toán sau backfill

**Actor:** `sysadmin`  
**Gói kiểm tra:** `MEM-000004`, `MEM-000005`

Luồng đã thao tác trên UI:

1. Đăng nhập bằng `sysadmin`.
2. Mở Hội viên -> `E2E Contract Customer` -> tab Gói.
3. Mở lần lượt `MEM-000004` và `MEM-000005`.
4. Kiểm tab Tổng quan, Người sử dụng và Quyền lợi / CLB.

Kết quả:

- `MEM-000004`: đã thu `16.000.000/16.000.000 (100%)`; điều kiện tỷ lệ thanh toán hiển thị “Đạt”.
- `MEM-000005`: đã thu `20.000.000/20.000.000 (100%)`; điều kiện tỷ lệ thanh toán hiển thị “Đạt”.
- Mỗi gói có một người sử dụng và một CLB `E2E Contract QA`.
- Không có quyền lợi vì sản phẩm chưa có `plan_benefits`; UI hiển thị “Gói chưa có quyền lợi”.
- Nút “Kích hoạt” vẫn bị khóa do ba điều kiện P02 hiển thị “Chưa có chính sách”.
- Console trình duyệt: không có warning/error.
- Backfill chạy lần đầu thêm 6 allocation còn thiếu; chạy lần hai thêm 0 dòng. Mọi payment đều có tổng allocation khớp số tiền phiếu.

### 2026-09-24 — Ma trận UI hội viên sinh từ hợp đồng

**Actor:** `sysadmin`  
**Hồ sơ:** `E2E-CT-MEM`  
**Gói kiểm tra:** `MEM-000001` đến `MEM-000005`

Các case đã kiểm trên UI:

1. Tìm theo số điện thoại `0999000001` trả đúng hội viên; từ khóa không tồn tại hiện empty state.
2. Lọc “Đang hoạt động” trả đúng hồ sơ; lọc “Bị khóa” hiện empty state.
3. Gói đơn `MEM-000001` và `MEM-000003`: tối đa 1 người, đã thu đủ `10.000.000/10.000.000`, điều kiện thanh toán “Đạt”.
4. Gói Family `MEM-000002`: tối đa 4 người, đã thu đủ `20.000.000/20.000.000`, điều kiện thanh toán “Đạt”.
5. Gói Family `MEM-000004` và `MEM-000005`: tỷ lệ thanh toán lần lượt `16.000.000/16.000.000` và `20.000.000/20.000.000`, đều “Đạt”.
6. Tab Người sử dụng hiển thị khách hợp đồng; tab Quyền lợi / CLB cho biết chưa có quyền lợi và có một CLB sử dụng.
7. Tab Sổ lượt, Yêu cầu và Phân công hiển thị đúng trạng thái rỗng.
8. Console trình duyệt không có warning/error.

Đối soát DB:

- Cả 5 gói đều truy ngược được về hợp đồng: `HD-00002`, `HD-00008`, `HD-00016`, `HD-00022`, `HD-00023`.
- Không có gói hội viên mồ côi hoặc gói được tạo thêm trong lượt test.
- Mỗi gói có một người sử dụng và một CLB; gói Family giữ snapshot tối đa 4 người với quota `shared`.

Finding cần sửa:

1. Màn Hội viên vẫn hiện nút “Thêm hội viên” và “Cấp gói từ đơn”, trái quyết định chỉ sinh hội viên từ hợp đồng.
2. “Thêm hội viên” gửi yêu cầu rồi bị backend từ chối bằng chính sách P01; UI nên không mở đường thao tác này.
3. Chọn `ORD-00002` đã có `MEM-000001` trong “Cấp gói từ đơn” hiển thị toast “Đã cấp gói từ đơn”, nhưng DB không tạo thêm gói. Dữ liệu không bị trùng, song thông báo thành công là sai và danh sách không nên chứa dòng đã cấp.
4. Tất cả gói vẫn “Chờ kích hoạt” vì ba điều kiện P02 chưa có chính sách; chưa thể kiểm trạng thái active, sổ lượt có dữ liệu, bảo lưu hoặc bàn giao sau kích hoạt.

### 2026-09-24 — Gỡ các đường tạo hội viên ngoài hợp đồng và kiểm replay

**FE:** `b708785`  
**Actor:** `sysadmin`

Các case đã kiểm trên UI:

1. `/hoi-vien` không còn nút “Thêm hội viên” và “Cấp gói từ đơn”.
2. Deep-link cũ `/hoi-vien?customerId=1` không mở form và không tạo thay đổi; màn chỉ hiển thị danh sách hội viên.
3. Chi tiết khách chưa có gói không còn nút “Tạo hội viên từ khách”; thay bằng câu “Gói hội viên được tạo từ hợp đồng ở màn Hợp đồng.”
4. `HD-00021` chạy từ Báo giá -> Chốt bán -> ghi phiếu thu `8.000.000` -> Xác nhận đã thanh toán -> Đang hiệu lực.
5. Sau khi hoàn tất, hệ thống tạo đúng `MEM-000006`, payment `8` và một allocation `8.000.000`.
6. Console trình duyệt không có warning/error.

Kiểm replay:

- Gọi lại lệnh xác nhận của `HD-00021` trả `idempotentReplay=true`, `membershipIds=[6]` và workflow `completed`.
- Sau replay vẫn chỉ có một membership, một payment và một allocation; không nhân đôi dữ liệu.
- FE đã phân nhánh `idempotentReplay` sang câu “Hợp đồng này đã được xác nhận thanh toán trước đó — không cấp thêm gói nào.”
- Không thể quan sát trực tiếp toast replay trên UI với hợp đồng đã hoàn tất vì nút xác nhận không còn hiển thị. Đây là bằng chứng API + code path, không ghi nhận là bằng chứng UI hoàn chỉnh.

Dữ liệu test được thêm:

- `CUS-0002` — `E2E Customer No Membership`, không có membership; dùng để kiểm câu hướng dẫn ở chi tiết khách hàng.
- `HD-00021` được hoàn tất; tạo `MEM-000006` và payment `8`.

Finding mới ngoài phạm vi sửa lần này:

- Form “Thêm khách hàng” không gửi `branchId`, nên backend trả 400 “Chi nhánh tiếp nhận là bắt buộc” kể cả khi người dùng đã chọn `E2E Contract QA` ở bộ chọn CLB toàn cục. Lỗi không hiện thành thông báo trên form. Fixture `CUS-0002` phải tạo qua API với `branchId=1` để tiếp tục kiểm thử.
