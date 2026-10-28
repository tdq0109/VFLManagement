# Sơ đồ cấu trúc Backend — VLF_CRM_Backend

> Tổng hợp ngày 21/09/2026 từ mã nguồn `E:\VFL Alpha Management\VLF_CRM_Backend`.
> Mục đích: bức tranh toàn cảnh từng thư mục, từng class và vai trò của nó, để mang sang tài khoản/phiên làm việc khác.
> Đi cùng tài liệu: `SO_DO_CAU_TRUC_FRONTEND_CRM_VFL.md`.

---

## 1. Tổng quan

| Hạng mục | Giá trị |
|---|---|
| Ngôn ngữ / nền | Java 21, Spring Boot 4.1.1 (Web, Data JPA, Security, Validation, Data Redis) |
| CSDL | PostgreSQL trên Supabase (qua Session Pooler cổng 5432), `ddl-auto: validate` — schema do SQL migration quản lý, JPA chỉ kiểm |
| Cache / phiên | Redis (lưu refresh token), bản Windows nằm ở `tools/redis/` |
| Auth | JWT HMAC-SHA256 (jjwt 0.12.6): access 15 phút, refresh 7 ngày (xoay vòng qua Redis) |
| Tài liệu API | springdoc-openapi → `/swagger-ui.html`, `/v3/api-docs` |
| Cổng | `8080`, tiền tố API `/api/v1` |
| CORS | `http://localhost:3000`, `http://localhost:5173` |
| Package gốc | `vn.vfl.crm` |
| Đa tenant | Mọi bảng có `tenant_id`; `TenantContextAspect` đặt biến phiên Postgres `crm.tenant_id`, `crm.user_id` cho RLS |

### 1.1 Kiến trúc tầng

```mermaid
flowchart LR
  FE["Frontend Next.js<br/>(proxy /api/*)"] -->|Bearer JWT| F[JwtAuthenticationFilter]
  F --> C[Controller]
  C --> S[Service / Command / Query]
  S --> R[Repository JPA]
  S --> Q[(SQL gốc qua JdbcTemplate/EntityManager)]
  R --> DB[(PostgreSQL + RLS)]
  Q --> DB
  S -.-> A[AuditService / LeadEventLog]
  F -.-> Redis[(Redis refresh token)]
  C -.lỗi.-> EH[GlobalExceptionHandler / ProblemDetailsHandler]
```

### 1.2 Hai "thế hệ" API cùng tồn tại (quan trọng)

| | Thế hệ 1 — API gốc (Phase 1) | Thế hệ 2 — API theo hợp đồng frontend vfl-web |
|---|---|---|
| Ví dụ | `/customers`, `/leads`, `/orders`, `/catalog/products`, `/memberships`… | `/lead`, `/san-pham`, `/khuyen-mai`, `/voucher`, `/auth/*` |
| Đặt tên | Tiếng Anh | Tiếng Việt không dấu, khớp `features/*/api.ts` của FE |
| Bao phản hồi | `ApiResponse<T>` + `PageResponse<T>` (trang từ 0) | JSON trần, `Paged` (trang từ 1), id dạng chuỗi |
| Lỗi | `GlobalExceptionHandler` | `ProblemDetailsHandler` (RFC 7807: `{title,status,errors}`) — hiện chỉ gắn `LeadFlowController` |
| Tổ chức service | 1 class/nghiệp vụ (`LeadService`, `ProductService`) | Tách **Command** (ghi) / **Query** (đọc) / **Flow** (luật thuần) |

---

## 2. Cây thư mục gốc

```
VLF_CRM_Backend/
├── pom.xml                         # Khai báo Maven: Spring Boot 4.1.1, Java 21, jjwt, postgresql, springdoc, lombok
├── mvnw, mvnw.cmd, .mvn/           # Maven wrapper
├── src/main/java/vn/vfl/crm/       # MÃ NGUỒN (chi tiết ở mục 3)
├── src/main/resources/
│   ├── application.yml             # Kết nối DB/Redis, JWT, CORS, log, swagger
│   └── db/seed/V999__mock_seed_data.sql   # Dữ liệu mẫu
├── src/test/java/.../CrmApplicationTests.java  # Test khởi động context
├── db/                             # Migration bổ sung theo ngày (chạy tay trên Supabase)
│   ├── 20260917_lead_pool_auto_lead.sql
│   ├── 20260918_san_pham_gia_san_khuyen_mai.sql
│   ├── 20260918_sua_gia_niem_yet_chua_vat.sql
│   ├── 20260919_gia_san_tu_uu_dai_toi_da.sql
│   └── 20260919_voucher.sql
├── tools/redis/                    # Redis 8.10.1 bản Windows (start.bat)
├── CRM_Phase_1.dbml / CRM_Phase_1_v2.dbml       # Thiết kế DB (DBML)
├── CRM_Phase_1_v2_migration.sql                 # Migration chính tạo schema
├── CRM_Phase_1_bo_sung_PostgreSQL.sql           # Bổ sung (view, index, ràng buộc)
├── CRM_Phan_tich_nghiep_vu_Phase_1_Ban_duyet_v1.md   # Phân tích nghiệp vụ
├── CRM_Phase_1_Function_Definition_v3.md             # Định nghĩa chức năng (mã ACC/MEM/CRM/FIN…)
├── thiet_ke_CRM_Phase_1.md                           # Thiết kế tổng
├── backend-log.txt                 # Log chạy thử
└── target/                         # Output build
```

```
src/main/java/vn/vfl/crm/
├── CrmApplication.java     # Điểm khởi động Spring Boot
├── config/        (5)      # Cấu hình: Security, Jackson, OpenAPI, ngữ cảnh tenant
├── security/      (5)      # JWT: tạo/kiểm token, filter, principal
├── exception/     (5)      # Xử lý lỗi tập trung
├── controller/    (19)     # REST endpoint, chia theo miền nghiệp vụ
├── service/       (34)     # Nghiệp vụ
├── dto/           (48)     # Request/Response
├── entity/        (79)     # Ánh xạ bảng JPA
└── repository/    (78)     # Spring Data JPA
```

---

## 3. Chi tiết từng thư mục / class

### 3.1 `CrmApplication.java`
Lớp `@SpringBootApplication`, hàm `main` khởi động ứng dụng.

### 3.2 `config/` — Cấu hình hệ thống

| Class | Vai trò |
|---|---|
| `SecurityConfig` | `SecurityFilterChain`: stateless, mở `/auth/*` và swagger, còn lại cần JWT; gắn `JwtAuthenticationFilter`, CORS, `PasswordEncoder` (BCrypt), `AuthenticationManager`. Bật `@EnableMethodSecurity`. |
| `JacksonConfig` | Bean `ObjectMapper` dùng chung: tự nạp module (JavaTime…), tắt `FAIL_ON_EMPTY_BEANS`. |
| `OpenApiConfig` | Khai báo tài liệu Swagger/OpenAPI (tiêu đề, security scheme Bearer). |
| `TenantContext` | Tiện ích tĩnh đọc người dùng hiện tại từ `SecurityContextHolder`: `getCurrentTenantId/UserId/TenantCode`, `hasPermission`, `hasRole`. |
| `TenantContextAspect` | AOP chạy trước mọi method `@Transactional`: `SET LOCAL crm.tenant_id / crm.user_id` trên kết nối JDBC → kích hoạt Row-Level Security của Postgres theo tenant. |

### 3.3 `security/` — Xác thực JWT

| Class | Vai trò |
|---|---|
| `JwtTokenProvider` | Sinh/parse/validate access & refresh token (HMAC-SHA256), đọc `userId`, `tenantId` từ token, trả thời hạn. |
| `JwtAuthenticationFilter` | `OncePerRequestFilter`: lấy Bearer token, kiểm hợp lệ, nạp lại `branchRoles`/`tenants`, dựng `TenantUserPrincipal` vào SecurityContext. |
| `JwtAuthenticationEntryPoint` | Trả JSON 401 khi request chưa xác thực. |
| `TenantUserPrincipal` | `UserDetails` mang ngữ cảnh đa tenant: userId, tenantId, vai trò (`ROLE_…`), quyền (mã thô), record `TenantInfo`. |
| `RefreshTokenData` | Dữ liệu refresh token lưu Redis, khoá `refresh:{tokenHash}`, TTL = số ngày refresh. |

### 3.4 `exception/` — Xử lý lỗi

| Class | Vai trò |
|---|---|
| `GlobalExceptionHandler` | `@RestControllerAdvice` chung cho API thế hệ 1: sai mật khẩu, tài khoản khoá, tenant không tồn tại, refresh lỗi, 403, validation, `IllegalArgument`, lỗi chung. |
| `ProblemDetailsHandler` | Advice ưu tiên cao nhất, **chỉ áp dụng `LeadFlowController`** (xem mục 5.4): trả `application/problem+json` (`title`, `status`, `errors{field:[msg]}`); bắt cả vi phạm ràng buộc DB (`DataIntegrity`), JSON sai định dạng. |
| `ProblemException` | Exception nghiệp vụ theo RFC 7807; factory `badRequest/notFound/conflict`, gom lỗi theo field (`field`, `add`, `throwIfAny`). FE đọc `title` làm thông điệp, `errors` gắn vào ô nhập. |
| `TenantNotFoundException` | 400 khi mã tenant không tồn tại. |
| `TokenRefreshException` | 401 khi refresh token hỏng/hết hạn/đã thu hồi. |

### 3.5 `controller/` — REST API (19 controller)

Tiền tố chung `/api/v1`. ★ = API thế hệ 2 (khớp frontend).

#### `controller/auth/`
| Class | Endpoint | Vai trò |
|---|---|---|
| ★ `AuthController` | `/api/auth` và `/api/v1/auth`: `POST /login`, `POST /refresh`, `POST /logout`, `POST /register`, `GET /me` | Đăng nhập (nhận **email**, dò email nhân viên hoặc login), cấp cặp token, xoay refresh, đăng xuất (thu hồi refresh), đăng ký, trả hồ sơ người dùng hiện tại (không token → 401). |

#### `controller/crm/` — Khách tiềm năng
| Class | Endpoint | Vai trò |
|---|---|---|
| ★ `LeadFlowController` | `/lead` — **22 endpoint**: `GET /`, `/pheu`, `/danh-muc`, `/tim-khach`, `/{id}`, `/{id}/hop-dong-cho-chot`, `/san-pham-ban-duoc`; `POST /`, `PUT /{id}/ho-so`, `POST /giao-sale`, `/{id}/hoat-dong`, `/{id}/lich-hen`, `/{id}/lich-hen/{lichHenId}/ket-qua`, `/{id}/den-clb`, `/{id}/tap-thu`, `/{id}/tap-thu/{tapThuId}/ket-qua`, `/{id}/hop-dong`, `/{id}/hop-dong/{hopDongId}/thu-tien`, `/{id}/chot`, `/{id}/dong`, `/{id}/do-mbs`, `/{id}/co-hoi-moi` | Toàn bộ màn Lead của FE: danh sách + phễu + danh mục lọc, tra khách trùng, chi tiết, giao sale, ghi hoạt động, lịch hẹn, lượt đến CLB, tập thử, lập hợp đồng & thu tiền ngay trong lead, chốt, đóng, đổ về MBS (tạo hội viên), mở cơ hội mới. |
| `LeadController` | `/leads`: `POST`, `GET`, `GET /{id}`, `POST /{id}/stage`, `POST /{id}/owner-assignments` | API lead gốc (đổi stage trực tiếp, giao chủ sở hữu). |
| `ActivityController` | `/customers/{customerId}/activities`: `POST`, `GET`, `POST /{activityId}/complete` | Hoạt động chăm sóc khách (API gốc). |

#### `controller/catalog/` — Sản phẩm, khuyến mãi, voucher
| Class | Endpoint | Vai trò |
|---|---|---|
| ★ `SanPhamController` | `/san-pham`: `GET /`, `GET /tong-quan`, `GET /{id}`, `POST /`, `PUT /{id}`, `PATCH /{id}/gia-san`, `PATCH /{id}/trang-thai` | Màn Sản phẩm: danh mục (lọc nhiều giá trị bằng dấu phẩy, trang từ 1), thẻ tổng quan theo loại, CRUD, đặt giá sàn, đổi trạng thái. |
| ★ `KhuyenMaiController` | `/khuyen-mai`: `GET /`, `POST /`, `PUT /{id}`, `PATCH /{id}/kich-hoat` | Tab Khuyến mãi (tự động áp theo kỳ); danh sách trả mảng trần, không phân trang. |
| ★ `VoucherController` | `/voucher`: `GET/POST /dot`, `PUT /dot/{id}`, `PATCH /dot/{id}/kich-hoat`, `POST /dot/{id}/phat-hanh`, `GET /`, `POST /{id}/thu-hoi`, `POST /kiem-ma`, `POST /su-dung` | Tab Voucher: đợt voucher, phát hành mã, thu hồi, **kiểm mã** (chỉ đọc) và **tiêu mã** (ghi sổ `voucher_redemptions`). |
| `CatalogController` | `/catalog`: `POST/GET /products`, `GET/PATCH /products/{id}`, `POST/GET /products/{productId}/versions`, `GET /product-versions/{id}` | API catalog gốc: sản phẩm và các version giá. |

#### Các miền khác (API gốc thế hệ 1)
| Class | Endpoint | Vai trò |
|---|---|---|
| `customer/CustomerController` | `/customers`: `POST`, `GET`, `GET /{id}`, `PATCH /{id}` | CRUD khách hàng. |
| `sales/OrderController` | `/orders`: `POST`, `GET`, `GET /{id}`, `POST /{id}/confirm`, `POST /{id}/cancel` | Đơn hàng (xác nhận/huỷ). |
| `finance/PaymentController` | `POST /payments`, `POST /payments/{id}/confirm`, `POST /payments/{id}/refund`, `GET /orders/{orderId}/payments` | Phiếu thu/hoàn tiền. |
| `membership/MembershipController` | `/memberships`: `POST /grant`, `GET`, `GET /{id}`, `POST /{id}/activate`, `POST /{id}/freezes` | Cấp thẻ hội viên từ đơn, kích hoạt, bảo lưu. |
| `membership/ChangeRequestController` | `/membership-change-requests`: `POST`, `GET`, `POST /{id}/approve`, `POST /{id}/reject` | Yêu cầu thay đổi thẻ (chuyển nhượng, gia hạn…) và duyệt. |
| `hr/EmployeeController` | `/employees`: `POST`, `GET`, `GET /{id}`, `PATCH /{id}` | Nhân viên. |
| `access/AccessController` | `/access`: `POST /tokens`, `DELETE /tokens/{id}`, `POST /check-in`, `POST /check-out/{visitId}`, `GET /active-visits` | Cấp/thu hồi thẻ ra vào, check-in/out, danh sách đang có mặt. |
| `admin/BranchController` | `/branches`: `POST`, `GET`, `GET /{id}`, `PATCH /{id}` | Chi nhánh (CLB). |
| `admin/RoleController` | `POST/GET /roles`, `POST /roles/{id}/permissions`, `GET /permissions` | Vai trò & gán quyền. |
| `admin/SpaceController` | `POST /spaces`, `GET /branches/{branchId}/spaces` | Phòng/khu tập trong chi nhánh. |
| `admin/TenantSettingsController` | `/settings`: `GET`, `PATCH` | Cấu hình tenant (JSON `settings`). |

### 3.6 `service/` — Nghiệp vụ (34 class)

#### `service/` (gốc)
| Class | Vai trò |
|---|---|
| `AuditService` | Ghi nhật ký append-only (ADM04) vào `audit_logs`: tenant/người làm/chi nhánh/thực thể/hành động/trước-sau, che dữ liệu nhạy cảm. |

#### `service/auth/`
| Class | Vai trò |
|---|---|
| `AuthService` | Đăng nhập (email hoặc login, dò email nhân viên), sinh token, lưu/xoay refresh trong Redis, logout, register. Lớp lớn nhất nhóm auth (~19KB). |
| `UserProfileService` | Dựng hồ sơ user theo hợp đồng FE: `fullName`, vai trò FE chữ thường (map `app_roles.code` → `ctv/staff/coach/leader/accountant/manager/director/ceo`, lấy cấp cao nhất), danh sách CLB (`locations`), cờ `allLocations` (ADMIN/DIRECTOR). |

#### `service/crm/lead/` ★ — Màn Khách tiềm năng (mẫu Command/Query/Flow)
| Class | Vai trò |
|---|---|
| `LeadFlow` | **Luật thuần** Lead Flow 8 stage, bản server của `features/lead/flow.ts`: stage nào đang mở, bước chuyển hợp lệ, stage tập thử, zone, chuẩn hoá/kiểm SĐT, parse id/thời gian. DB chặn giá trị stage (`ck_leads_stage`), lớp này chặn **bước chuyển**. |
| `LeadQueryService` | **Đọc** (~43KB): danh sách lọc/sắp xếp/phân trang bằng SQL, đếm phễu (dựng theo `v_lead_funnel`), lọc nhanh "Hẹn hôm nay", "Lệch dữ liệu", danh mục lọc, nhân viên, tra khách trùng, chi tiết lead + bằng chứng từng stage (nạp theo lô), hợp đồng chờ chốt, dòng sự kiện. |
| `LeadCommandService` | **Ghi** (~49KB, lớn nhất hệ thống): tạo lead, sửa hồ sơ, giao sale, ghi hoạt động, đặt/cập nhật lịch hẹn, ghi nhận đến CLB, đặt/kết quả tập thử, chốt đăng ký, đóng lead, đổ về MBS, mở cơ hội mới. Mỗi lệnh 1 transaction, đổi stage luôn kèm bằng chứng + dòng `lead_stage_history`. Thông điệp lỗi bám theo `mockApi.ts` của FE. |
| `LeadHopDongService` | Lập hợp đồng và thu tiền **ngay trong luồng lead** (khách chưa là hội viên nên không dùng màn Hợp đồng được). Ghi `orders`, `order_items` (chụp giá, VAT), `contracts` (số HD-xxxxx), `payments`. Giá luôn **chưa VAT**. Trả `KetQua`, liệt kê `sanPhamBanDuoc`. |
| `LeadActorResolver` | Xác định "người đang thao tác" (record `Actor`): tenant, user, nhân viên, phạm vi CLB; `canSee`, `branchScope`. |
| `LeadEventLog` | Nhật ký sự kiện lead ngoài các bảng history (đặt hẹn, đến CLB, tập thử, gắn hợp đồng, đổ MBS, sửa hồ sơ) — lưu `audit_logs` với `entity_type` riêng, `action` = khoá i18n. |

#### `service/crm/` (API gốc)
| Class | Vai trò |
|---|---|
| `LeadService` | Tạo lead, đổi stage, đánh dấu won, giao chủ, list/get (API `/leads`). |
| `ActivityService` | Tạo/hoàn thành/liệt kê hoạt động theo khách. |

#### `service/catalog/sanpham/` ★ — Màn Sản phẩm + Khuyến mãi
| Class | Vai trò |
|---|---|
| `SanPhamFlow` | Luật dùng chung: map mã DB ↔ mã FE (loại, loại hình tập, nhóm PT), khuyến mãi đang chạy (`KmDangChay`), tính giá sau giảm, **4 cảnh báo danh mục** (phải khớp `canhBaoSanPham()` trong FE `gia.ts` và mock), giá sàn từ ưu đãi tối đa. |
| `SanPhamQueryService` | Đọc: 1 dòng màn = `products` gộp version đang hiệu lực; lọc/sắp xếp/phân trang trong bộ nhớ; tổng quan theo loại; chi tiết; danh sách khuyến mãi. |
| `SanPhamCommandService` | Ghi: tạo/sửa sản phẩm — **đổi trường thuộc về giá sinh version mới** (không sửa tại chỗ vì `order_items` trỏ vào version), đặt giá sàn, đổi trạng thái, tạo/sửa/bật-tắt khuyến mãi. |

#### `service/catalog/voucher/` ★ — Voucher
| Class | Vai trò |
|---|---|
| `VoucherFlow` | Luật dùng chung: map mã DB ↔ FE, sinh mã, tính tiền giảm (mọi số tiền **chưa VAT**). |
| `VoucherQueryService` | Đọc đợt & mã; `danhGia` là **nơi duy nhất** quyết định mã tiêu được không và giảm bao nhiêu — dùng chung cho kiểm mã và tiêu mã. |
| `VoucherCommandService` | Ghi: tạo/sửa/bật-tắt đợt, phát hành, thu hồi, **tiêu mã** (`suDung`) qua đúng `danhGia` rồi ghi sổ; giới hạn đếm trên `voucher_redemptions`, chống tiêu trùng bằng unique index `ux_vr_mot_ma_mot_lan`. |

#### `service/catalog/` (API gốc)
| Class | Vai trò |
|---|---|
| `ProductService` | CRUD `products`. |
| `ProductVersionService` | Tạo/liệt kê/lấy `product_versions` (version_no tự tăng). |

#### Các miền khác
| Class | Vai trò |
|---|---|
| `customer/CustomerService` | CRUD + tìm khách. *Lỗi mở: lưu trước rồi mới dò trùng SĐT, nhưng DB có unique `ux_customers_tenant_phone`.* |
| `sales/OrderService` | Tạo/xác nhận/huỷ đơn, list/get. |
| `finance/PaymentService` | (FIN02) Ghi phiếu thu có idempotency key, xác nhận (kích hoạt CRM07 → lead won), hoàn tiền, liệt kê theo đơn. |
| `membership/MembershipGrantService` | (MEM02) Tạo membership từ order item đã xác nhận — idempotent. |
| `membership/MembershipActivationService` | (MEM03) Kích hoạt khi đạt tỉ lệ thanh toán, đặt thời hạn hiệu lực. |
| `membership/MembershipFreezeService` | (MEM05) Yêu cầu bảo lưu (kiểm số lần/số ngày tối đa). |
| `membership/ChangeRequestService` | (MEM10) Nộp/duyệt/từ chối yêu cầu thay đổi thẻ. |
| `hr/EmployeeService` | CRUD nhân viên. |
| `access/AccessTokenService` | Cấp/thu hồi token ra vào (lưu hash). |
| `access/CheckInService` | (ACC02/03) Check-in/out: kiểm token → người tham gia → thẻ → chi nhánh → giờ → bảo lưu → trạng thái; lượt bị từ chối ghi `access_attempts`. |
| `admin/BranchService`, `RoleService`, `SpaceService`, `TenantSettingsService` | Quản trị chi nhánh, vai trò/quyền, phòng tập, cấu hình tenant. |

### 3.7 `dto/` — Đối tượng truyền dữ liệu (48 file)

**Thế hệ 2 (★) — gom thành 2 file record lồng nhau cho mỗi màn:**

| File | Nội dung |
|---|---|
| `dto/lead/LeadCommands` | Thân request lệnh ghi Lead: `TaoLead, HoSo, GiaoSale, HoatDong, LichHen, CapNhatLichHen, DenClb, TapThu, KetQuaTapThu, DongHopDong, ThuTien, LapHopDong, ChotDangKy, DongLead`. |
| `dto/lead/LeadViews` | Dữ liệu trả về Lead, khớp `features/lead/types.ts`: `KhachHang, NguonLead, NguonChiTiet, NhanVienRutGon, DichVu, LichHen, LuotDen, BuoiTapThu, HopDongRutGon, SanPhamBan, HoatDongGanNhat, LeadTomTat, SuKienLead, LeadChiTiet, Paged, NguonDem, PheuLead, DanhMucLead, LeadDangMo, KetQuaTimKhach`. |
| `dto/sanpham/SanPhamCommands` | `SanPhamInput, DatGiaSan, DoiTrangThai, KhuyenMaiInput, DoiKichHoat`. |
| `dto/sanpham/SanPhamViews` | `SanPham` (sản phẩm gộp version hiệu lực), `TongQuanLoai, TongQuanSanPham, KhuyenMai, Paged`. |
| `dto/voucher/VoucherCommands` | `DotInput, PhatHanhInput, ThuHoiInput, DoiKichHoat, KiemMaInput, SuDungInput`. |
| `dto/voucher/VoucherViews` | `DotVoucher, MaVoucher, KetQuaKiemMa, Paged`. |

Quy ước ★: id & thời gian là chuỗi (ISO-8601 UTC), tiền là số nguyên VND chưa VAT, tỉ lệ 0–1, field null không ghi ra.

**Thế hệ 1 — class Request/Response riêng lẻ (Lombok `@Getter`):**

| Thư mục | Class |
|---|---|
| `dto/common` | `ApiResponse<T>` (bao `ok/error`), `PageResponse<T>` (phân trang) |
| `dto/auth` | `LoginRequest` (email/login + mật khẩu), `RefreshRequest`, `RegisterRequest`, `TokenResponse` (+ `UserInfo`: fullName/email/role/locations/allLocations) |
| `dto/access` | `CheckInRequest`, `CheckInResponse`, `TokenRequest` |
| `dto/admin` | `AssignPermissionsRequest`, `BranchResponse`, `CreateBranchRequest`, `UpdateBranchRequest`, `CreateRoleRequest`, `RoleResponse`, `CreateSpaceRequest`, `SpaceResponse` |
| `dto/catalog` | `CreateProductRequest`, `ProductResponse`, `CreateVersionRequest`, `ProductVersionResponse` |
| `dto/crm` | `CreateLeadRequest`, `LeadResponse`, `StageChangeRequest`, `CareAssignmentRequest`, `CreateActivityRequest`, `ActivityResponse` |
| `dto/customer` | `CreateCustomerRequest` (mã khách do DB sinh), `UpdateCustomerRequest`, `CustomerResponse` |
| `dto/finance` | `CreatePaymentRequest`, `PaymentResponse` |
| `dto/hr` | `CreateEmployeeRequest`, `UpdateEmployeeRequest`, `EmployeeResponse` |
| `dto/membership` | `GrantRequest`, `FreezeRequest`, `ChangeRequestDTO`, `MembershipResponse` |
| `dto/sales` | `CreateOrderRequest`, `OrderItemRequest`, `OrderResponse` |

### 3.8 `entity/` — Ánh xạ bảng (79 entity, 11 nhóm)

Mọi entity có `tenant` (FK `tenants`) trừ `Tenant` và `Permission`.

#### `entity/tenant/` — Đa tenant
| Entity | Bảng | Vai trò |
|---|---|---|
| `Tenant` | `tenants` | Doanh nghiệp/chuỗi CLB: mã, tên, múi giờ, tiền tệ, `settings` JSON. |
| `TenantUserRole` | `tenant_user_roles` | Vai trò cấp tenant của user. |

#### `entity/platform/` — Nền tảng, tổ chức, phân quyền
| Entity | Bảng | Vai trò |
|---|---|---|
| `User` | `users` | Tài khoản đăng nhập (login, hash mật khẩu, provider), gắn `Employee`. |
| `Employee` | `employees` | Hồ sơ nhân viên (mã, CLB chính, CCCD/tài khoản ngân hàng mã hoá, trạng thái). |
| `Branch` | `branches` | Chi nhánh/CLB. |
| `Space` | `spaces` | Phòng/khu tập của chi nhánh (sức chứa, đặt độc quyền). |
| `AppRole` / `Permission` / `AppRolePermission` | `app_roles` / `permissions` / `app_role_permissions` | RBAC: vai trò, quyền, gán quyền cho vai trò. |
| `UserBranchRole` | `user_branch_roles` | Vai trò của user theo từng chi nhánh (quyết định `locations` ở FE). |
| `JobRole` / `EmployeeJobRole` | `job_roles` / `employee_job_roles` | Chức danh nghiệp vụ (sale, PT, lễ tân…) theo thời gian & chi nhánh. |
| `ServiceType` | `service_types` | Loại dịch vụ (gym, yoga, PT…). |
| `AuditLog` | `audit_logs` | Nhật ký thao tác (cũng chứa sự kiện lead). |

#### `entity/customer/` — Khách hàng & Lead
| Entity | Bảng | Vai trò |
|---|---|---|
| `Customer` | `customers` | Khách: mã (CUSxxxx do DB sinh), SĐT/`has_phone`, Facebook PSID, CCCD mã hoá, nguồn, người giới thiệu, đồng ý marketing. |
| `CustomerBranch` | `customer_branches` | Khách thuộc CLB nào. |
| `CustomerCareAssignment` | `customer_care_assignments` | Nhân viên chăm sóc khách tại CLB theo thời gian. |
| `Lead` | `leads` | Cơ hội bán: stage (8 giá trị), sale phụ trách, dịch vụ quan tâm, loại cơ hội (`new_sale`/tái ký…), thẻ nguồn, đơn/phiếu won. |
| `LeadActivity` | `lead_activities` | Hoạt động/lịch hẹn của lead (gọi, nhắn, hẹn…), kết quả. |
| `LeadStageHistory` | `lead_stage_history` | Lịch sử đổi stage (kèm payment/order bằng chứng). |
| `LeadOwnerHistory` | `lead_owner_history` | Lịch sử giao sale. |
| `LeadSource` / `SourceDetail` | `lead_sources` / `source_details` | Nguồn lead và nguồn chi tiết. |
| `ClubVisit` | `club_visits` | Lượt khách đến CLB (lễ tân, sale, PT tiếp, kết quả). |
| `Member` | `members` | Hội viên (tạo khi "đổ MBS"). |

#### `entity/product/` — Sản phẩm & giá
| Entity | Bảng | Vai trò |
|---|---|---|
| `Product` | `products` | Sản phẩm: mã, loại, nhóm doanh thu, hình thức tập, nhóm PT. |
| `ProductVersion` | `product_versions` | **Version giá** (hiệu lực `valid_from/to`): giá niêm yết, giá sàn, thuế, kỳ hạn, số buổi, số người, tỉ lệ kích hoạt, luật bảo lưu/huỷ, trần ưu đãi. |
| `PlanBenefit` | `plan_benefits` | Quyền lợi của version (dịch vụ, số đơn vị, giới hạn ngày/giờ). |
| `PlanBranchAccess` | `plan_branch_access` | Version được dùng ở CLB nào. |
| `Promotion` / `PromotionProduct` | `promotions` / `promotion_products` | Khuyến mãi tự động theo kỳ và sản phẩm áp dụng. |

#### `entity/voucher/`
| Entity | Bảng | Vai trò |
|---|---|---|
| `VoucherCampaign` | `voucher_campaigns` | Đợt voucher: loại, kiểu ưu đãi (giảm tiền/%/tặng buổi-tháng-ngày), kỳ, giới hạn lượt, cho phép dưới giá sàn. |
| `VoucherCampaignProduct` | `voucher_campaign_products` | Sản phẩm áp dụng. |
| `Voucher` | `vouchers` | Từng mã phát hành (gắn khách, trạng thái, thu hồi). |
| `VoucherRedemption` | `voucher_redemptions` | Sổ tiêu mã (đơn, số tiền giảm, dưới sàn, người duyệt). |

#### `entity/sales/` — Bán hàng & tài chính
| Entity | Bảng | Vai trò |
|---|---|---|
| `Order` / `OrderItem` | `orders` / `order_items` | Đơn hàng (gắn khách, lead, kênh) và dòng hàng (chụp version, giá, giảm, thuế, quà tặng, buổi/ngày thưởng). |
| `Contract` | `contracts` | Hợp đồng của đơn (số HD, ký, điều khoản chụp lại). |
| `Payment` | `payments` | Phiếu thu/chi (hướng, phương thức, trạng thái, phí POS, idempotency). |
| `PaymentAllocation` | `payment_allocations` | Phân bổ phiếu thu vào dòng hàng. |
| `PaymentInstallment` | `payment_installments` | Lịch trả góp. |
| `InstallmentAllocation` / `InstallmentCreditAllocation` | … | Phân bổ tiền/giảm trừ vào kỳ góp. |
| `CreditNote` / `CreditNoteItem` | `credit_notes` / `credit_note_items` | Phiếu giảm trừ/hoàn. |
| `SalesAttribution` / `SalesCreditEvent` | `sales_attributions` / `sales_credit_events` | Chia doanh số cho nhân viên và ghi nhận doanh số theo tiền thực thu. |

#### `entity/membership/` — Thẻ hội viên
| Entity | Bảng | Vai trò |
|---|---|---|
| `Membership` | `memberships` | Thẻ sinh từ order item: trạng thái, hiệu lực, **chụp lại luật** của version (số người, tỉ lệ kích hoạt, bảo lưu, huỷ muộn…). |
| `MembershipParticipant` | `membership_participants` | Người dùng thẻ (chủ thẻ + người đi kèm). |
| `MembershipEntitlement` | `membership_entitlements` | Quyền lợi thực tế của thẻ (đơn vị, giới hạn). |
| `UsageLedger` | `usage_ledger` | Sổ trừ/cộng đơn vị (booking, check-in, điều chỉnh). |
| `MembershipBranchAccess` | `membership_branch_access` | CLB được vào. |
| `MembershipFreeze` | `membership_freezes` | Bảo lưu. |
| `MembershipChangeRequest` / `MembershipChange` | … | Yêu cầu thay đổi (có duyệt) và thay đổi đã áp dụng. |
| `MembershipStaffAssignment` | `membership_staff_assignments` | PT/nhân viên phụ trách thẻ. |

#### `entity/booking/` — Lịch & đặt chỗ
| Entity | Bảng | Vai trò |
|---|---|---|
| `ClassSeries` | `class_series` | Lớp định kỳ (RRULE, HLV mặc định, sức chứa). |
| `Session` | `sessions` | Buổi tập cụ thể. |
| `SessionStaff` | `session_staff` | Nhân sự đứng buổi (thù lao chụp lại). |
| `Booking` / `BookingEvent` | `bookings` / `booking_events` | Đặt chỗ (kể cả tập thử cho lead) và lịch sử trạng thái. |
| `TrialOutcome` | `trial_outcomes` | Danh mục kết quả tập thử. |
| `ConsultationAppointment` | `consultation_appointments` | Lịch hẹn tư vấn của lead. |

#### `entity/access/` — Ra vào
| Entity | Bảng | Vai trò |
|---|---|---|
| `AccessToken` | `access_tokens` | Thẻ/QR ra vào (hash). |
| `AccessVisit` | `access_visits` | Lượt check-in/out. |
| `AccessAttempt` | `access_attempts` | Lượt quẹt (kể cả bị từ chối, mã lý do). |

#### `entity/hr/` — Nhân sự & lương
| Entity | Bảng | Vai trò |
|---|---|---|
| `ShiftTemplate` / `EmployeeShift` | … | Mẫu ca và ca được phân. |
| `EmployeeAttendance` / `AttendanceBreak` | … | Chấm công và giờ nghỉ. |
| `EmployeeBusyBlock` | `employee_busy_blocks` | Khung bận của nhân viên (chống trùng lịch). |
| `LeaveRequest` | `leave_requests` | Nghỉ phép. |
| `CompensationTerm` | `compensation_terms` | Điều khoản lương (lương cơ bản, phí buổi, % hoa hồng). |
| `StaffEarning` | `staff_earnings` | Khoản thu nhập phát sinh (từ doanh số / buổi dạy). |
| `PayrollPeriod` / `PayrollSlip` / `PayrollLine` / `PayrollPayment` | … | Kỳ lương, phiếu lương, dòng lương, chi trả. |

#### `entity/kpi/`
| Entity | Bảng | Vai trò |
|---|---|---|
| `KpiTarget` | `kpi_targets` | Chỉ tiêu KPI theo CLB/nhân viên/vai trò, kỳ, chỉ số. |

### 3.9 `repository/` — Spring Data JPA (78 interface)

Mỗi entity có 1 `XxxRepository extends JpaRepository<Xxx, Long>`. Phần lớn chỉ dùng CRUD mặc định. Những repository có truy vấn riêng:

| Repository | Truy vấn đáng chú ý |
|---|---|
| `UserRepository` | `findAllByLoginWithTenant`, `findAllByEmployeeEmailWithTenant` (đăng nhập bằng email), `findByTenantIdAndLogin` |
| `UserBranchRoleRepository` | `findByTenantIdAndUserIdWithRoleAndBranch` (dựng `locations`) |
| `TenantUserRoleRepository` | `findByTenantIdAndUserIdWithRole` |
| `AppRolePermissionRepository` | `findByTenantIdAndRoleIdInWithPermission` |
| `CustomerRepository` | `findByTenantIdAndPhone`, `search` (@Query) |
| `LeadRepository` | `findByTenantIdAndStage`, `...AndBranchIdAndAssignedSaleId`, `...AndCustomerIdAndBranchId` |
| `LeadActivityRepository`, `OrderRepository`, `PaymentRepository`, `MembershipRepository`, `MembershipFreezeRepository` (`countActiveFreezes`), `ProductVersionRepository`, `CustomerCareAssignmentRepository` (`findActiveByCustomerBranchId`), `AccessVisitRepository` (`...CheckedOutAtIsNull`), `AccessTokenRepository` (`findByTenantIdAndTokenHash`), `EmployeeRepository` | Lọc theo tenant + khoá nghiệp vụ, idempotency key |

Các service thế hệ 2 (`LeadQueryService`, `SanPhamQueryService`, `VoucherQueryService`) dùng thêm **SQL gốc** cho lọc/đếm phễu phức tạp thay vì repository.

---

## 4. Luồng nghiệp vụ chính

### 4.1 Đăng nhập
`AuthController.login` → `AuthService.login` (tìm user theo email/login qua `UserRepository`, kiểm BCrypt) → `JwtTokenProvider` sinh token → lưu `RefreshTokenData` vào Redis → `UserProfileService.enrich` dựng `role/locations/allLocations` → `TokenResponse`.

### 4.2 Lead Flow 8 stage (màn chính đã chạy thật)
```
Tạo lead → Giao sale → Hẹn (lich-hen) → Đến CLB (den-clb) → Tập thử (tap-thu) → Lập HĐ + thu tiền → Chốt (won) → Đổ MBS (tạo Member)
                                                            ↘ Đóng lead (lost) → Mở cơ hội mới
```
`LeadFlowController` → `LeadCommandService` (kiểm bước bằng `LeadFlow`, người làm bằng `LeadActorResolver`) → ghi `leads` + `lead_stage_history` + bằng chứng (`consultation_appointments`, `club_visits`, `bookings`, `orders/contracts/payments` qua `LeadHopDongService`) → `LeadEventLog` ghi sự kiện → trả `LeadViews.LeadChiTiet` dựng bởi `LeadQueryService`.

### 4.3 Đổi giá sản phẩm
`SanPhamController.update` → `SanPhamCommandService`: nếu trường giá đổi → đóng version cũ (`valid_to`) + tạo `product_versions` mới; hợp đồng cũ vẫn trỏ version cũ.

### 4.4 Voucher
`kiem-ma` → `VoucherQueryService.danhGia` (chỉ đọc). `su-dung` → `VoucherCommandService.suDung` → gọi lại `danhGia` → ghi `voucher_redemptions` (unique index chặn tiêu trùng).

### 4.5 Bán hàng gốc (Phase 1)
`OrderService.createOrder` → `confirmOrder` → `PaymentService.recordPayment/confirmPayment` (lead won) → `MembershipGrantService.grant` → `MembershipActivationService.activate` (đủ tỉ lệ thanh toán) → `CheckInService` dùng thẻ.

---

## 5. Trạng thái & điểm cần lưu ý (tại 21/09/2026)

1. **Đã khớp FE**: `/auth/*`, `/lead/*` (22 endpoint), `/san-pham`, `/khuyen-mai`, `/voucher`.
2. **FE vẫn đang gọi mock cho Sản phẩm/Voucher**: `CRM-VFL/src/lib/manHinh.ts` chỉ có `MAN_CO_API = ['/lead']`, dù backend đã có API → thêm `'/san-pham'` vào để bật.
3. **Thiếu endpoint**: FE gọi `GET /san-pham/thong-ke` nhưng backend chưa có. Chưa có API cho `/hoi-vien`, `/nhan-vien`, `/hop-dong`, `/dat-lich`, `/ban-hang-quay`, `/tong-quan` (backend chỉ có bản gốc `/customers`, `/employees`, `/orders`, `/memberships`…).
4. **Lỗi xác nhận: `ProblemDetailsHandler` chỉ gắn `LeadFlowController`** (`assignableTypes = {LeadFlowController.class}`). Các service Sản phẩm/Khuyến mãi/Voucher ném `ProblemException`, nhưng `GlobalExceptionHandler` không bắt loại này → rơi vào `handleGeneral` → trả **500 "An unexpected error occurred"** thay vì 400/404/409 kèm lỗi theo field. Sửa: thêm `SanPhamController`, `KhuyenMaiController`, `VoucherController` vào `assignableTypes`.
5. **Lỗi mở**: `CustomerService.create` lưu trước rồi mới dò trùng SĐT (va unique index).
6. **Dữ liệu**: thiếu nguồn `DATA_REPORT` trong `lead_sources`; `ck_customers_has_contact` chưa có ở DB (kiểm ở tầng ứng dụng).
7. **Bảo mật**: `application.yml` đang chứa **mật khẩu DB Supabase và JWT secret dạng chữ thường** → nên chuyển sang biến môi trường và đổi secret nếu repo từng bị chia sẻ.
8. Bảng HR/lương, booking, KPI, credit note, trả góp **mới có entity + repository**, chưa có service/controller.
