# CRM Phase 1 — Định nghĩa chức năng v3

Ngày cập nhật: 08/09/2026  
Trạng thái: đặc tả chức năng và kế hoạch triển khai; chưa phải migration production.

Tài liệu này thay thế bản v2 về phạm vi chức năng. CRM phục vụ CLB VFL trước, có nền tảng cách ly tenant để cung cấp cho doanh nghiệp khác về sau. Workbook, tài liệu cũ và mã nguồn CRM tham khảo là nguồn đối chiếu, không phải chỉ dẫn tự động mở rộng phạm vi. Bộ bàn giao hiện có DBML v2 với 73 bảng, 278 khóa ngoại và migration đã kiểm thử trên PostgreSQL cục bộ. Có cấu trúc dữ liệu không có nghĩa 67 function đã được lập trình trong ứng dụng. Phần tham khảo Krayin/EspoCRM và đặc tả use case nằm ở mục 13–16.

## 1. Mục tiêu, phạm vi và nguyên tắc

CRM quản lý hành trình một người từ nguồn khách, lead, chăm sóc, tham quan/trial, bán dịch vụ, thanh toán, cấp quyền, đặt lịch, sử dụng dịch vụ đến tái tục. Nhân sự, ca, chấm công, thu nhập và lương được giữ trong Phase 1 vì là một phần yêu cầu vận hành CLB.

Phase 1 triển khai cho tenant VFL. Mỗi tenant là một doanh nghiệp sử dụng CRM và có thể có nhiều CLB. Dữ liệu khách hàng, hội viên, nhân viên, sản phẩm, giao dịch, lịch và báo cáo chỉ thuộc tenant đã xác thực.

~~~mermaid
flowchart TD
    P[Nền tảng CRM] --> V[VFL - tenant đầu tiên]
    P --> X[Doanh nghiệp khác - giai đoạn thương mại hóa]
    V --> V1[CLB VFL 1]
    V --> V2[CLB VFL 2]
    X --> X1[CLB của tenant khác]
~~~

Một function là một năng lực nghiệp vụ có tác nhân, đầu vào, quy tắc, trạng thái và kết quả. Tìm kiếm, lọc, phân trang và form thêm/sửa là thao tác bên trong function. Một function có thể dùng nhiều màn hình và một màn hình có thể gọi nhiều function.

Mức đáp ứng:

- D: DB mục tiêu có dữ liệu chính; ứng dụng vẫn phải triển khai transaction, kiểm tra và phân quyền.
- Q: cần chốt chính sách nghiệp vụ trước khi tự động hóa hoặc nghiệm thu.
- M: đánh dấu khoảng thiếu so với DB v1; đối chiếu phần bổ sung đã giao ở mục 5. Phần để giai đoạn sau được ghi riêng, không ngầm coi đã hỗ trợ trong DB v2.

Không coi một cột status, một màn hình hiện có hoặc một bảng audit là bằng chứng đầy đủ cho cả một workflow. Các giao dịch tiền, quyền dùng, sổ lượt, lịch và payroll phải có nguồn sự kiện, idempotency và lịch sử.

## 2. Mô hình tenant và cách ly dữ liệu

### 2.1. Mục tiêu triển khai

Chọn một PostgreSQL database, dùng chung schema và phân tách bằng tenant_id. VFL là tenant đầu tiên. Không triển khai billing SaaS, trang tự đăng ký, gói tính năng, giới hạn usage hay cổng self-service trong Phase 1.

DBML v2 có bảng tenants với:

- id, code và tên doanh nghiệp;
- status gồm active, suspended, archived;
- timezone mặc định, cấu hình cơ bản, created_at, updated_at;
- unique code.

71 bảng nghiệp vụ có tenant_id NOT NULL, bao gồm bảng con, bảng nối, lịch sử, audit, allocation và ledger. Cộng tenants và permissions dùng chung thành 73 bảng. File metadata, job/outbox chưa có bảng riêng trong bộ này; khi triển khai hạ tầng tương ứng phải mang tenant scope. Các khóa idempotency hiện nằm ở bảng nguồn. permissions là danh mục chung chỉ đọc; app_roles và quan hệ gán quyền thuộc tenant.

Các quan hệ quan trọng phải dùng khóa tham chiếu ghép (tenant_id, id) hoặc constraint tương đương. Không chấp nhận order của tenant A trỏ sang customer, branch, employee, membership hoặc product version của tenant B. Mã người dùng, mã CLB, mã khách, mã hội viên, mã nhân viên, số chứng từ và idempotency key có uniqueness theo phạm vi nghiệp vụ của tenant.

users là tài khoản riêng của tenant, unique (tenant_id, login); cùng email có thể có hai tài khoản độc lập ở hai doanh nghiệp. tenant_user_roles gồm id, tenant_id, user_id, role_id, created_at và chỉ cấp quyền toàn tenant. user_branch_roles tiếp tục cấp quyền theo CLB; không thay thế hoặc tự nâng quyền từ bảng này sang tenant_user_roles. Hai bảng gán quyền hiện chưa có thời hạn; thu hồi qua command quản trị có audit. Hiệu lực vai trò nghề nghiệp được lưu riêng ở employee_job_roles.

Tài khoản quản trị nền tảng là phạm vi vận hành riêng, không phải role quản lý CLB. Quản lý VFL được cấp quyền trên tenant VFL; không có quyền tự động trên tenant khác. Chức năng provision tenant chỉ dành cho platform operator nội bộ.

### 2.2. Xác thực, RLS và server authorization

API lấy tenant từ session/JWT đã xác thực hoặc context do gateway nội bộ đặt. Client có thể gửi branch_id để lọc trong phạm vi được cấp, nhưng tenant_id do client gửi không bao giờ là căn cứ cấp quyền. Endpoint tạo/sửa phải lấy tenant từ context và kiểm tra mọi foreign key trong cùng tenant.

PostgreSQL Row-Level Security được bật và FORCE cho bảng nghiệp vụ và tenants. Login ứng dụng không là chủ bảng, không có BYPASSRLS/superuser, được cấp nhóm NOLOGIN crm_app. Spring đặt crm.tenant_id và crm.user_id bằng set_config(..., true) trong transaction trên đúng connection đang dùng. Thiếu tenant thì không thấy dữ liệu; commit/rollback kết thúc context cục bộ. crm_current_tenant_id()/crm_current_user_id() chỉ đọc context, không xác thực người dùng.

Policy tối thiểu:

- tenant chỉ đọc được dòng có tenant_id bằng current tenant;
- Spring áp dụng quyền CLB từ user_branch_roles, quyền toàn tenant từ tenant_user_roles, cùng permission theo thao tác và trường dữ liệu; RLS hiện chỉ bảo vệ tenant, không tự thực hiện RBAC theo CLB;
- platform operator dùng đường vận hành được audit riêng, không tắt RLS cho request nghiệp vụ thông thường;
- view, materialized/report query, export, background job, cache key và file storage đều phải mang tenant scope;
- audit log ghi tenant, actor, branch, entity, action, request/idempotency key và before/after đã che dữ liệu nhạy cảm.

Danh mục permissions dùng chung có thể đọc; app_roles, app_role_permissions và tenant_user_roles phải được gán theo tenant. Role nghề nghiệp SALE, PT, HR và role ứng dụng CRM_MANAGER, PAYMENT_CONFIRMER, PAYROLL_APPROVER là hai khái niệm khác nhau.

### 2.3. ID và dữ liệu nhạy cảm

Giữ kiểu ID lớn tăng dần nếu không có yêu cầu thay đổi. Mã hiển thị có thể có sequence theo tenant nhưng phải có unique constraint trong tenant. Điện thoại khách không unique vì gia đình có thể dùng chung; dùng tìm kiếm chuẩn hóa và quy trình cảnh báo trùng. CCCD/định danh nhạy cảm phải mã hóa, có keyed lookup hash và audit khi xem/xuất.

## 3. Danh mục 67 function

64 function của v2 được giữ lại và cập nhật theo tenant, owner, approval, lịch khả dụng và các finding review. Bổ sung CRM09, HR11 và MEM10.

### 3.1. CRM — Khách hàng, cơ hội bán và chăm sóc

| ID / function | Tác nhân và xử lý chính | Dữ liệu/API mục tiêu | Mức |
|---|---|---|---|
| CRM01 — Quản lý hồ sơ khách hàng thống nhất | CS/Sale tạo, tìm, cập nhật một hồ sơ cho lead, trial, mua hàng và hội viên; cảnh báo trùng nhưng không tự gộp; điện thoại gia đình không unique. | customers, members; GET/POST/PATCH /api/v1/customers | D |
| CRM02 — Quản lý nguồn và giới thiệu khách | Quản lý chuẩn hóa source/detail; lưu nguồn ban đầu của customer và nguồn riêng của từng lead, không ghi đè lịch sử. | lead_sources, source_details, customers, leads; GET/POST /api/v1/lead-sources | D |
| CRM03 — Quản lý cơ hội bán hàng | Tạo pipeline new/contacted/appointment/visited/trial/consulting/won/lost; một customer có nhiều lead; lưu opportunity type, lost reason và lịch sử stage. Won chỉ được đánh dấu bởi handler nhận khoản thu confirmed đầu tiên; ngoại lệ gói miễn phí dùng request đã duyệt và áp dụng làm nguồn theo Q01. | leads, lead_stage_history, orders, payments; POST /api/v1/leads/{id}/stage | D/Q/M |
| CRM04 — Phân công và theo dõi chăm sóc | Manager gán/chuyển owner opportunity; owner customer theo CLB là quan hệ riêng; activity có thể tồn tại trước lead và có assignee, actor, due time, status. Lịch sử owner không mất khi bàn giao. | customer_care_assignments, lead_owner_history, lead_activities; POST /api/v1/leads/{id}/owner-assignments, GET /api/v1/work-queue | D/M |
| CRM05 — Quản lý liên hệ và lịch hẹn tư vấn | Sale/CS ghi call, task, meeting và appointment. Activity bắt buộc customer_id, lead_id nullable; appointment có start/end, status, branch và người phụ trách; không dùng sessions cho tư vấn. | lead_activities, consultation_appointments; POST /api/v1/customers/{id}/activities, POST /api/v1/consultation-appointments | D/M |
| CRM06 — Tiếp nhận khách tham quan | Ghi visit vào/ra, CLB, nhân viên tiếp và outcome; nối cùng customer/lead; không tiêu dùng quota tập luyện. | club_visits, customers, leads; POST /api/v1/club-visits | D |
| CRM07 — Theo dõi chuyển đổi sang mua dịch vụ | Xem hành trình lead → order → confirmed receipt → membership. Handler idempotent ghi won_at, payment/order nguồn và stage history; không cấp quyền bằng cách sửa stage. | leads, lead_stage_history, orders, payments, contracts, members, memberships; POST /api/v1/orders/{id}/confirm | D/Q/M |
| CRM08 — Chăm sóc và cơ hội tái tục | Job tìm membership sắp hết, tạo/đóng renewal opportunity và activity theo khóa chống trùng; opportunity giữ source_membership_id. | leads, lead_activities, memberships, membership_staff_assignments; POST /api/v1/renewal-jobs/run | D/Q/M |
| CRM09 — Phân công và bàn giao người chăm sóc khách theo CLB | Manager đặt đúng một customer owner active cho mỗi (tenant, branch, customer); bàn giao có hiệu lực, lý do và người duyệt; reassign khi offboarding; opportunity owner không bị đổi ngầm. | customer_branches, customer_care_assignments, lead_owner_history; GET/POST /api/v1/customers/{id}/care-assignments | D/M |

CRM09 dùng khoảng nửa mở [valid_from, valid_until). SQL exclusion theo (tenant_id, customer_branch_id, tstzrange(valid_from, valid_until)) chặn chồng cả quá khứ, hiện tại và tương lai. customer_branches unique theo (tenant_id, customer_id, branch_id). lead_owner_history áp dụng exclusion tương tự theo lead_id. Một khoảng kết thúc đúng lúc khoảng sau bắt đầu là hợp lệ.

### 3.2. CAT — Sản phẩm, giá và chính sách dịch vụ

| ID / function | Tác nhân và xử lý chính | Dữ liệu/API mục tiêu | Mức |
|---|---|---|---|
| CAT01 — Quản lý danh mục dịch vụ và sản phẩm | Quản lý phân biệt Gym/Pilates/PT/bơi, package và retail; ngừng bán không xóa lịch sử. | service_types, products; GET/POST/PATCH /api/v1/catalog/products | D |
| CAT02 — Quản lý phiên bản giá và chính sách bán | Tạo version mới khi đổi giá/thuế/thời hạn/chính sách; version đã bán immutable; xác định version hiệu lực tại lúc bán. | product_versions; POST /api/v1/catalog/product-versions | D/Q |
| CAT03 — Cấu hình quyền lợi sử dụng gói | Cấu hình access/class/PT, quota, mức trừ, shared/per-person và ngày/giờ; không suy từ tên/mã gói. | plan_benefits, product_versions; GET/POST /api/v1/catalog/benefits | D/Q |
| CAT04 — Cấu hình phạm vi CLB và người dùng | Thiết lập branch access, số participant, bearer policy; danh sách rỗng không mặc định toàn hệ thống. | plan_branch_access, product_versions; POST /api/v1/catalog/branch-access | D/Q |

### 3.3. SAL — Đơn bán và hợp đồng

| ID / function | Tác nhân và xử lý chính | Dữ liệu/API mục tiêu | Mức |
|---|---|---|---|
| SAL01 — Lập đơn bán dịch vụ | Sale tạo draft order/items, snapshot price/tax/benefit; payer có thể khác người dùng gói; order thuộc customer/lead và tenant. | orders, order_items, products, product_versions; POST /api/v1/orders | D |
| SAL02 — Bán nhanh tại quầy | POS dùng cùng order model cho vé ngày/bơi/retail; xác nhận → FIN → cấp bearer/retail; retail không sinh membership. | orders, order_items, payments, memberships, membership_participants; POST /api/v1/pos/orders | D/Q |
| SAL03 — Áp giá giảm và quyền lợi tặng | Tính giá không âm, snapshot discount/gift/bonus và lý do; voucher engine ngoài Phase 1. | order_items; POST /api/v1/orders/{id}/discounts | D/Q |
| SAL04 — Quản lý vòng đời hợp đồng | Lập/ký/void/chấm dứt, nối hợp đồng trước; signed không đồng nghĩa đã thu hoặc đã được tập; thay đổi phải phối hợp FIN/MEM. | contracts, orders; POST /api/v1/contracts | D/Q |
| SAL05 — Phân chia và ghi nhận doanh số người bán | Sales attribution theo nhóm SALE/PT, tổng mỗi nhóm 100%; event theo confirmed cash/legacy basis snapshot; không cộng hai nhóm thành revenue CLB. | sales_attributions, sales_credit_events, payment_allocations; POST /api/v1/sales-credit/rebuild | D/Q |
| SAL06 — Phát hành và tra cứu chứng từ bán | Hiển thị/in hợp đồng, order receipt nội bộ và file liên kết; chưa gồm hóa đơn điện tử/chữ ký số. | contracts, orders, payments; GET /api/v1/documents/{type}/{id} | D/Q |

### 3.4. FIN — Thanh toán và công nợ

| ID / function | Tác nhân và xử lý chính | Dữ liệu/API mục tiêu | Mức |
|---|---|---|---|
| FIN01 — Lập lịch phải thu | Chia nghĩa vụ theo installment; tổng khớp order và rule credit; thay lịch có audit/version. | payment_installments, orders; POST /api/v1/orders/{id}/installments | D/Q |
| FIN02 — Ghi nhận và xác minh thu tiền | Tạo pending rồi confirm/failed/void; chỉ confirmed tính thu; một payment một method; retry có tenant-scoped idempotency key. | payments; POST /api/v1/payments, POST /api/v1/payments/{id}/confirm | D |
| FIN03 — Phân bổ thanh toán | Phân bổ receipt/refund vào order item và installment cùng tenant; tổng khớp, làm tròn nhất quán; allocation là căn cứ kích hoạt/quota/doanh số. | payment_allocations, installment_allocations; POST /api/v1/payments/{id}/allocations | D/Q |
| FIN04 — Theo dõi công nợ và đối soát | Tính obligation sau issued credit − thu ròng; hiển thị nợ kỳ và nợ order; policy chặn dùng là rule riêng. | orders, credit_notes, credit_note_items, payments, installment_allocations, installment_credit_allocations; GET /api/v1/receivables | D/Q/M |
| FIN05 — Điều chỉnh giảm nghĩa vụ phải thu | draft → issued khi người có quyền duyệt/phát hành; approved_by/issued_at là bằng chứng, không có status approved. Phân giảm theo item và installment; không tự tạo refund. | credit_notes, credit_note_items, installment_credit_allocations; POST /api/v1/credit-notes | D/Q/M |
| FIN06 — Ghi nhận và xác minh hoàn tiền | Refund tham chiếu receipt confirmed, kiểm soát tổng hoàn, không xóa thu cũ; điều chỉnh quyền/earning theo policy. | payments, allocations, sales_credit_events; POST /api/v1/payments/{id}/refund | D/Q |

### 3.5. MEM — Hội viên và quyền sử dụng dịch vụ

| ID / function | Tác nhân và xử lý chính | Dữ liệu/API mục tiêu | Mức |
|---|---|---|---|
| MEM01 — Quản lý tư cách hội viên | Tạo một member profile/customer; active/blocked/archived là trạng thái hồ sơ; trạng thái membership được hiển thị riêng và là nguồn tính quyền. | members, customers; GET/POST/PATCH /api/v1/members | D/Q |
| MEM02 — Cấp gói và người sử dụng | Sinh đúng số membership; family là một instance nhiều participant, quota shared/per-person theo benefit; bearer không tạo member giả; grant/bonus idempotent. | memberships, membership_participants, membership_entitlements, membership_branch_access, usage_ledger, order_items; POST /api/v1/memberships/grant | D/Q |
| MEM03 — Kích hoạt và xác định hiệu lực gói | Kiểm tra confirmed allocation, chữ ký và policy; gói miễn phí bắt buộc qua duyệt free_activation; không chia cho 0; access/booking kiểm tra timestamp, freeze, branch và debt. | memberships, membership_changes, membership_change_requests, payments, payment_allocations; POST /api/v1/memberships/{id}/activate | D/Q/M |
| MEM04 — Phân công Sale chăm sóc và PT phụ trách gói | Lưu assignment theo package và lịch sử; khác customer owner, lead owner, attribution và session teacher. | membership_staff_assignments, employees, employee_job_roles; POST /api/v1/memberships/{id}/staff | D |
| MEM05 — Quản lý bảo lưu | Request/approve/reject/cancel freeze, kiểm tra overlap/limit và booking tương lai; extension là change riêng, không sửa lịch sử. | membership_freezes, membership_changes, memberships, bookings; POST /api/v1/memberships/{id}/freezes | D/Q |
| MEM06 — Thực hiện tái tục và cộng hạn | Tách renew cấp membership mới liên kết gói cũ với extension cộng hạn hiện tại; một yêu cầu chỉ thực hiện đúng một nhánh. | memberships, membership_changes, orders, contracts; POST /api/v1/memberships/{id}/renew | D/Q |
| MEM07 — Nâng cấp và chuyển nhượng gói | Request được duyệt mới áp dụng; upgrade xử lý quyền cũ/new; transfer đóng participant cũ, thu hồi token và xử lý booking tương lai, không đổi lịch sử. | membership_changes, membership_participants, usage_ledger, access_tokens, bookings; POST /api/v1/memberships/{id}/change | D/Q/M |
| MEM08 — Hủy quyền sử dụng gói | Chỉ applied change mới dừng quyền; phối hợp credit/refund nếu có; không suy cancellation thành hoàn toàn bộ tiền. | memberships, membership_changes, access_tokens, bookings; POST /api/v1/memberships/{id}/cancel | D/Q/M |
| MEM09 — Tra cứu và điều chỉnh sổ lượt | Balance từ append-only ledger; available = balance − reservation hợp lệ; reversal/adjustment có nguồn và audit; show sửa qua SCH08. | usage_ledger, membership_entitlements, bookings; GET/POST /api/v1/memberships/{id}/usage | D |
| MEM10 — Yêu cầu thay đổi gói và phê duyệt | CS gửi request extension/transfer/upgrade/cancellation/free_activation; manager duyệt/reject; approved request chỉ là quyết định, handler áp dụng riêng và idempotent; free approval không bỏ qua debt/contract/other conditions. | membership_change_requests, membership_changes, audit_logs; POST /api/v1/membership-change-requests, POST /api/v1/membership-change-requests/{id}/approve | D/M |

### 3.6. ACC — Kiểm soát ra/vào CLB

| ID / function | Tác nhân và xử lý chính | Dữ liệu/API mục tiêu | Mức |
|---|---|---|---|
| ACC01 — Cấp và thu hồi mã sử dụng | Cấp QR/barcode/RFID cho participant; thu hồi khi mất/chuyển nhượng/hủy; thẻ chung nhiều gói là scope mở rộng. | access_tokens, membership_participants; POST /api/v1/access-tokens | D/M |
| ACC02 — Kiểm tra và ghi nhận vào CLB | Kiểm tra token/member/package/branch/time/freeze/debt/access entitlement; lock và consume access một lần; từ chối có reason. | access_visits, access_attempts, usage_ledger, memberships; POST /api/v1/access/check-in | D/Q |
| ACC03 — Ghi nhận ra CLB | Đóng đúng visit đang mở; không consume thêm; auto-close chỉ khi policy được cấu hình và ghi nguồn. | access_visits; POST /api/v1/access/check-out | D/Q |
| ACC04 — Giám sát và đối soát ra/vào | Xem active visits, history, denied attempts; correction/reversal có quyền và audit; denied không phải visit hợp lệ. | access_visits, access_attempts, audit_logs; GET /api/v1/access/reconciliation | D |

### 3.7. SCH — Lịch dịch vụ, booking và thực hiện buổi tập

| ID / function | Tác nhân và xử lý chính | Dữ liệu/API mục tiêu | Mức |
|---|---|---|---|
| SCH01 — Lập lịch buổi và lịch lặp | Tạo session/series, sinh occurrence không trùng và giữ series_occurrence_at immutable khi reschedule; service type khác session thực tế. | class_series, sessions, spaces, service_types; POST /api/v1/sessions | D |
| SCH02 — Phân giáo viên và kiểm tra lịch rảnh | Kiểm tra job role/branch và unified availability gồm shifts, approved leave, teaching, consultation và private busy; lock lại lúc ghi. | session_staff, sessions, employee_job_roles, v_employee_calendar; POST /api/v1/sessions/{id}/staff | D/Q/M |
| SCH03 — Đặt chỗ và giữ lượt | Kiểm tra entitlement tại thời điểm học, branch, sức chứa, lịch khách; pending có TTL; reserve quota trong transaction; waitlist không chiếm quota. | bookings, sessions, usage_ledger, membership entitlements; POST /api/v1/bookings | D/Q |
| SCH04 — Quản lý danh sách chờ và xác nhận | Waitlist không chiếm seat/quota; khi promote phải kiểm tra lại policy, lịch và quyền; lưu actor/time. | bookings, booking_events; POST /api/v1/sessions/{id}/waitlist/promote | D/Q |
| SCH05 — Đổi và hủy lịch | Phân biệt hủy booking và hủy session; kiểm tra xung đột với participant/staff/space; nhả reservation theo cancellation policy. | bookings, booking_events, sessions, session_staff, usage_ledger; POST /api/v1/bookings/{id}/reschedule | D/Q |
| SCH06 — Quản lý buổi thử và kết quả trial | Trial có thể không có paid membership; vẫn giữ customer/lead, schedule và capacity; outcome nối CRM07, chưa tự diễn giải F.O/F.A nếu chưa chốt. | bookings, trial_outcomes, sessions, leads; POST /api/v1/trials | D/Q |
| SCH07 — Điểm danh, hoàn tất và no-show | Chuyển trạng thái booking đúng quyền; consume đúng một lần theo consumption_cycle; no-show penalty khác show thực học; ghi staff thực dạy. | bookings, booking_events, session_staff, usage_ledger, staff_earnings; POST /api/v1/sessions/{id}/attendance | D/Q |
| SCH08 — Sửa sai show và ghi đè | Reversal cũ đúng một lần; reopen tăng cycle và giữ quota lại; kiểm tra earning/payroll impact; audit bắt buộc. | booking_events, bookings, usage_ledger, staff_earnings, audit_logs; POST /api/v1/bookings/{id}/corrections | D/Q |

### 3.8. HR — Nhân sự, công và thu nhập

| ID / function | Tác nhân và xử lý chính | Dữ liệu/API mục tiêu | Mức |
|---|---|---|---|
| HR01 — Quản lý hồ sơ, vai trò và nghỉ việc | HR/manager quản lý profile, job role/branch hiệu lực; offboarding có ngày hiệu lực, chặn assignment mới, reassign customer/lead/membership work, xử lý lịch tương lai, deactivate user và giữ attribution/session/payroll history. | employees, employee_job_roles, users, customer_care_assignments, lead_owner_history; POST /api/v1/employees/{id}/offboarding | D/Q/M |
| HR02 — Lập ca và phân ca | Manager/HR tạo, đổi, hủy ca qua đêm; kiểm tra overlap, approved leave, teaching, consultation và private busy trong transaction; ảnh hưởng phải được resolve trước commit. | shift_templates, employee_shifts, v_employee_calendar; POST /api/v1/shifts | D/Q/M |
| HR03 — Ghi nhận thời gian làm việc | Ghi actual attendance/break; không trộn member check-in; thiếu checkout là exception, không tự lấy now để tính lương. | employee_attendance, attendance_breaks; POST /api/v1/attendance | D |
| HR04 — Điều chỉnh và duyệt công | Validate interval/break/shift; approval mới vào payroll; request sửa và audit riêng nếu cần. | employee_attendance, attendance_breaks, audit_logs; POST /api/v1/attendance/{id}/approve | D/Q |
| HR05 — Quản lý nghỉ phép | Request/approve/reject/cancel leave, xử lý lớp/hẹn/ca bị ảnh hưởng; leave balance tích lũy là scope mở nếu chưa có policy. | leave_requests, employee_shifts, sessions, session_staff, v_employee_calendar; POST /api/v1/leave-requests | D/Q |
| HR06 — Quản lý điều kiện tính lương | Snapshot compensation terms theo hiệu lực; policy text chỉ là metadata, chỉ tính tự động rule đã đặc tả. | compensation_terms; POST /api/v1/compensation-terms | D/Q |
| HR07 — Ghi nhận và duyệt tiền dạy/hoa hồng | Teaching lấy session_staff thực tế; commission lấy sales credit basis đã chốt; earning pending/approved/rejected và reversal/adjustment append-only. | staff_earnings, sales_credit_events, session_staff; POST /api/v1/staff-earnings | D/Q |
| HR08 — Lập và tính nháp bảng lương | Một slip/employee/payroll period; lấy attendance và earning approved, snapshot terms và adjustment có lý do. | payroll_periods, payroll_slips, payroll_lines, staff_earnings, compensation_terms; POST /api/v1/payroll-periods/{id}/calculate | D/Q |
| HR09 — Duyệt, khóa và điều chỉnh bảng lương | Approved/locked snapshot không tính lại bằng mức hiện tại; kỳ sau dùng adjustment; void/rebuild phải xử lý nguồn earning đã liên kết. | payroll_periods, payroll_slips, payroll_lines, staff_earnings; POST /api/v1/payroll-slips/{id}/approve | D/Q |
| HR10 — Ghi nhận chi lương và đối soát | Ghi nhiều lần chi, confirmed/reversal, còn phải trả; chưa tích hợp chuyển khoản tự động. | payroll_payments, payroll_slips, payroll_lines; POST /api/v1/payroll-slips/{id}/payments | D/Q |
| HR11 — Lịch bận và tra cứu lịch rảnh nhân viên | View hợp nhất shifts (availability window), approved leave, sessions/session_staff, consultation appointments/activities và private busy blocks. Không copy session rows; attendance actual chỉ dùng payroll, không tự làm busy planned. Manager đổi ca phải resolve conflict. | employee_busy_blocks, consultation_appointments, v_employee_calendar; GET /api/v1/employees/{id}/availability | D/M |

v_employee_calendar là read model/view. employee_shifts biểu diễn khoảng có thể làm việc; leave, teaching, consultation và private busy là các khoảng bận. Availability conflict phải kiểm tra ở server với khóa/transaction; không dựa riêng vào lịch đã tải trên trình duyệt.

### 3.9. RPT — Chỉ tiêu và báo cáo

| ID / function | Tác nhân và xử lý chính | Dữ liệu/API mục tiêu | Mức |
|---|---|---|---|
| RPT01 — Quản lý target và commit | Target tenant/branch/team/employee theo metric/basis/period; actual query từ nguồn; không chia cho zero. | kpi_targets; GET/POST /api/v1/kpi-targets | D/Q |
| RPT02 — Báo cáo kinh doanh và công nợ | Tách contract value, confirmed cash/net, receivable, credit/refund, fee, sales/PT credit; dashboard tenant/branch scoped và truy vết source. | orders, contracts, payments, allocations, credit notes, sales events, leads; GET /api/v1/reports/sales | D/Q |
| RPT03 — Báo cáo hội viên và sử dụng | Đếm member unique có entitlement hợp lệ; tách membership status, access, bookings, trial, no-show và show thực học. | members, memberships, ledger, access, sessions, bookings; GET /api/v1/reports/membership-usage | D/Q |
| RPT04 — Báo cáo công, thu nhập và chi lương | Approved attendance, teaching/commission earnings, payroll, paid/outstanding; phân bổ nhiều CLB chỉ khi có basis đã chốt. | attendance, staff earnings, payroll; GET /api/v1/reports/payroll | D/Q |

### 3.10. ADM — Quản trị hệ thống

| ID / function | Tác nhân và xử lý chính | Dữ liệu/API mục tiêu | Mức |
|---|---|---|---|
| ADM01 — Provision tenant, CLB và không gian | Platform operator tạo tenant; tenant admin tạo branch/space/timezone/capacity; branch thuộc đúng tenant. | tenants, branches, spaces; POST /platform/v1/tenants, POST /api/v1/branches | D/M |
| ADM02 — Quản lý tài khoản và xác thực | Tenant admin tạo/khóa user, liên kết employee, login theo tenant; reset/SSO/session là hạ tầng riêng. | users, employees, tenant_user_roles; POST /api/v1/users | D/M |
| ADM03 — Phân quyền function và phạm vi dữ liệu | Gán permission xem/sửa/xác nhận/duyệt/phân công/xuất theo tenant + CLB; server kiểm tra; role nghề nghiệp không thay app role. | permissions, app_roles, app_role_permissions, user_branch_roles, tenant_user_roles; POST /api/v1/access/assignments | D/M |
| ADM04 — Truy vết thao tác nghiệp vụ | Audit append-only, before/after đã che, entity/tenant/branch/actor/request; audit không thay request queue. | audit_logs; GET /api/v1/audit-logs | D |
| ADM05 — Quản lý tham số vận hành | Cấu hình hiện tại trong tenants.settings theo JSON schema có schema_version, thay đổi có audit; chính sách gói lưu product_versions/snapshot. Chưa có bộ máy cấu hình theo khoảng hiệu lực hoặc công thức tùy ý. | tenants.settings, product_versions, audit_logs; GET/PATCH /api/v1/settings | D/Q |

## 4. Quy tắc nghiệp vụ và workflow bắt buộc

### 4.1. Customer, owner, activity và lead

customers là hồ sơ một người; members là hồ sơ hội viên mở rộng; memberships là instance gói đã cấp. Không tạo thêm customer khi cùng người mua thêm gói. Một customer có thể có nhiều quan hệ CLB trong cùng tenant. Chưa có mô hình khách pháp nhân/B2B; doanh nghiệp thuê CRM nằm ở tenants, không phải customers.

customer_care_assignments lưu owner customer theo branch và khoảng hiệu lực. lead_owner_history lưu owner của từng opportunity. Owner customer, owner lead, Sale chăm sóc membership, người hưởng attribution và giáo viên thực dạy là các quan hệ khác nhau.

lead_activities giữ tên bảng cũ, thêm customer_id NOT NULL, branch_id NOT NULL, lead_id nullable, assigned_employee_id, status và cancelled_at. employee_id là người thực hiện; scheduled_at là hạn/hẹn đơn giản; completed_at/outcome là kết quả. Không có starts_at/ends_at ở bảng này: lịch chiếm tài nguyên nằm trong consultation_appointments. Khi tạo chăm sóc cho khách tại CLB, service tạo/kiểm tra customer_branches trước trong cùng transaction. Liên kết lead sau chỉ hợp lệ khi cùng customer, branch và tenant.

Owner history không được overlap. Reassignment phải có actor, effective time, reason và audit. Offboarding không xóa lịch sử; phải chuyển công việc active/future cho owner mới trước khi user bị deactivate.

### 4.2. Won và idempotency

Quyết định đã chốt: lead chuyển won khi order confirmed có receipt confirmed đầu tiên, amount > 0; không yêu cầu đã thu đủ mới won. Spring khóa lead rồi order trước khi xác nhận thu/phân bổ và gọi crm_record_first_collection_win trong cùng transaction. Helper ghi lead_stage_history cùng won_at/won_payment_id/won_order_id, retry không lặp. API stage thường không được ghi won trực tiếp. Refund về sau không tự đảo won.

Ngoại lệ miễn phí: chỉ ghi won khi yêu cầu free_activation đã được duyệt và áp dụng thành công cho dòng đơn giá trị 0. crm_record_free_activation_win lưu membership_request_id trong history và won_order_id, không tạo payment giả. Cấp member khi cấp gói cho từng participant có customer; bearer không có member. Kích hoạt quyền là bước độc lập với việc tồn tại hồ sơ.

Mọi handler tiền, grant, approval, booking consume, renewal job và payroll rebuild có idempotency_key scoped by tenant. Retry cùng key phải trả cùng kết quả hoặc không tạo thêm side effect.

### 4.3. Membership, free package và request approval

Member profile status (active, blocked, archived) không được dùng thay membership status (pending, active, frozen, expired, cancelled, exhausted). UI phải hiển thị hai lớp trạng thái.

membership_change_requests là hàng chờ nghiệp vụ, không phải membership_changes đã áp dụng. Request types Phase 1: extension, transfer, upgrade, cancellation, free_activation. CS gửi; manager hoặc role được ủy quyền approve/reject. Approval chỉ cho phép handler áp dụng riêng; handler kiểm tra lại payment, contract, debt, freeze, participant và policy khác. Free approval không bypass các điều kiện còn lại.

Grant package cho family tạo một membership nhiều participant; grant package số lượng 3 tạo ba instance nếu product policy không phải family. Bearer day/pool pass dùng token/participant không định danh và không tạo member giả. Initial grant/bonus là ledger entries; không ghi số dư trực tiếp.

### 4.4. Lịch nhân viên và xung đột

Availability hợp nhất từ:

1. employee_shifts — availability window, kể cả ca qua đêm;
2. approved leave_requests;
3. sessions và session_staff;
4. consultation_appointments có starts_at và ends_at;
5. employee_busy_blocks — private/manual busy.

employee_attendance và attendance_breaks phản ánh actual payroll, không tự biến thành busy block planned. v_employee_calendar chỉ đọc từ dữ liệu gốc; không materialize bản sao session. Việc phân/đổi ca, phân teacher, đặt consultation và approve leave phải dùng cùng conflict checker trong transaction. Manager chịu trách nhiệm resolve affected appointment/session trước commit.

### 4.5. Offboarding

Offboarding có effective date và các bước:

1. ngăn assignment mới từ thời điểm hiệu lực;
2. reassign customer owners, lead owners, active activities, membership care;
3. xử lý session/consultation tương lai và ca/leave/busy tương lai;
4. đóng role assignments theo effective date;
5. deactivate login;
6. giữ sales attribution, session_staff, attendance, earning và payroll history.

Nếu chưa có bảng workflow offboarding riêng, employees.employment_status, end_date, owner reassignment records và audit phải đủ để truy vết. Có thể thêm request queue sau khi chốt yêu cầu phê duyệt HR.

### 4.6. Tiền, credit và công nợ

orders/contracts là thỏa thuận; payments là thu/hoàn; memberships/entitlements là quyền. Credit note issued giảm nghĩa vụ, refund confirmed giảm cash, và hai việc không tự thay thế nhau.

payment_installments.amount_due là nghĩa vụ gốc trước credit. installment_credit_allocations phân credit item vào đợt cùng đơn; chỉ credit issued được trừ. Không giảm amount_due thêm lần nữa. Finance chỉ định đợt được giảm, tổng phân bổ bằng credit item khi đơn có lịch trả và không vượt nghĩa vụ gốc từng đợt. FIN01/04/05 dùng cùng quy tắc; SQL deferred triggers kiểm tra trạng thái cuối transaction. payments.amount luôn dương, receipt/refund xác định dấu dòng tiền; pos_fee là chi phí có dấu riêng, không nhân dấu refund lần nữa.

### 4.7. Dashboard và tenant scope

Dashboard không lưu bản sao số liệu nguồn. Mọi view/report nhận tenant context, branch filter, period và timezone; joins phải aggregate từng nguồn trước khi join để không nhân tiền. Export, cache key và scheduled report mang tenant_id.

## 5. Delta DBML mục tiêu

Các cấu trúc dưới đây đã được phản ánh trong DBML v2 và migration đi kèm. DBML biểu diễn bảng/khóa/check/index; SQL bổ sung RLS, exclusion, trigger, helper và view.

### 5.1. Nền tenant và RBAC

- tenants.
- Thêm tenant_id vào mọi operational table và index/policy tương ứng.
- tenant_user_roles cấp quyền toàn tenant; user_branch_roles giữ nguyên trách nhiệm quyền CLB. Không tự chuyển quyền CLB thành quyền toàn tenant.
- app_roles và app_role_permissions thuộc tenant; permissions là danh mục chung không có tenant_id, runtime chỉ được đọc.
- Composite FKs (tenant_id, id) cho branch/customer/employee/product/order/membership/session/payroll và bảng nối.
- audit_logs và khóa chống lặp tại bảng nguồn có phạm vi tenant; cấu hình hiện tại ở tenants.settings.

### 5.2. CRM và lịch

- customer_branches — customer thuộc/đã tương tác với branch trong tenant.
- customer_care_assignments — owner customer theo branch, effective range, assigned_by, reason.
- lead_owner_history — owner lead theo effective range.
- lead_stage_history — from_stage/to_stage, changed_by, changed_at, payment_id/order_id hoặc membership_request_id, idempotency_key và dấu is_migration_snapshot.
- Mở rộng leads: opportunity_type, source_membership_id, won_at, won_payment_id, won_order_id.
- Mở rộng lead_activities theo customer-first schema ở mục 4.1.
- consultation_appointments là bảng riêng có starts_at/ends_at/status/customer/lead/branch/employee/space/activity.
- employee_busy_blocks.
- v_employee_calendar có security_invoker và tenant RLS; service lọc CLB/quyền xem lịch và che lý do bận riêng.

### 5.3. Membership và tài chính

- membership_change_requests: requested_by, decided_by/decided_at/decision_reason, status, effective_at, expected_membership_updated_at, applied_change_id/applied_at, idempotency_key. Trạng thái requested → approved/rejected/cancelled; approved → applied/cancelled. Proposal đã gửi bất biến; sửa thì hủy và tạo yêu cầu mới.
- Transfer bắt buộc old_participant_id và new_customer_id; upgrade bắt buộc target_product_version_id; extension có proposed_valid_until. Các FK đều kèm tenant. proposal JSON chứa schema version và phần giải trình/quy đổi đã đặc tả, không thay các FK này.
- installment_credit_allocations với tenant, credit note item, installment, amount.
- Gói free approval phải liên kết request; không tự xem price=0 là đã approved.

Các bảng trên không thay thế các bảng nguồn hiện tại. History/ledger/event append-only; status hiện tại là projection có nguồn sự kiện.

## 6. API, adapter giao diện và giới hạn frontend hiện tại

### 6.1. Nguyên tắc API

API v1 dùng route theo domain, JSON response có tenant metadata nếu cần nhưng không nhận tenant từ client để authorize. Các mutation nhận Idempotency-Key; error chuẩn gồm tenant_scope_denied, branch_scope_denied, version_conflict, schedule_conflict, approval_required và already_applied.

Các endpoint tối thiểu:

| Nghiệp vụ | Endpoint chính |
|---|---|
| Customer/owner/activity | GET /customers, POST /customers/{id}/care-assignments, POST /customers/{id}/activities |
| Lead/stage/won | POST /leads, POST /leads/{id}/stage, internal POST /orders/{id}/confirmed-event |
| Appointment/availability | POST /consultation-appointments, GET /employees/{id}/availability |
| Sale/finance | POST /orders, POST /payments/{id}/confirm, POST /credit-notes, POST /payments/{id}/refund |
| Membership approval | POST /membership-change-requests, POST /membership-change-requests/{id}/approve, POST /memberships/{id}/apply-change |
| Scheduling | POST /sessions, POST /bookings, POST /bookings/{id}/reschedule, POST /sessions/{id}/attendance |
| HR/offboarding | POST /employees/{id}/offboarding, POST /shifts, POST /leave-requests |
| Reporting | GET /reports/sales, /reports/membership-usage, /reports/payroll |

tenant_user_roles cùng user_branch_roles, app_role_permissions là nguồn quyền. API có thể trả primaryRole phục vụ giao diện cũ nhưng server kiểm tra permission + tenant + CLB + ownership + quyền trường dữ liệu. Body không được quyết định tenant_id, actor, approved_by, role cấp cao hoặc allLocations; command quản trị riêng lấy actor từ principal.

### 6.2. Backend authoritative contract

Backend được chọn là project Java 21, Spring Boot 4.1.1 tại D:/Work/VFL CRM/crm theo pom.xml, có JPA, Spring Security và PostgreSQL; hiện là project khởi tạo, chưa phải backend đã triển khai đủ nghiệp vụ. Đây là nơi sẽ xây API, transaction, tenant context và server authorization. vfl-web là frontend React/TypeScript; mock/adapter mang tên .NET là giả định cũ cần chuyển sang hợp đồng Spring Boot.

Đăng nhập nhận tenant code + login, tra tài khoản trong tenant đó rồi xác minh credentials. Request nghiệp vụ lấy tenant/user từ Spring Security principal đã xác thực; không cho đổi tenant bằng header X-Tenant-ID hoặc body. Không dùng mô hình identity chung nhiều tenant trong Phase 1.

Mỗi use case @Transactional đặt SELECT set_config('crm.tenant_id', :tenantId, true) và set_config('crm.user_id', :userId, true) trên cùng connection JPA trước query nghiệp vụ. crm_current_tenant_id()/crm_current_user_id() chỉ đọc giá trị. Không đặt ở connection thứ hai hoặc chỉ trong filter trước khi transaction bắt đầu. Transaction đọc cũng phải có context; commit/rollback kết thúc context, không dùng SET cấp session. Tắt Open Session in View, không lazy-load sau transaction. Exception phải rollback và kiểm tra không rò context khi pool tái sử dụng connection.

Background job và scheduler không có authenticated request nên phải iterate tenant active, mở một transaction riêng cho từng tenant, set context tường minh, chạy nghiệp vụ, commit/rollback rồi clear. Không chạy một job cross-tenant trong cùng tenant context. Các helper nghiệp vụ mục tiêu gồm crm_current_tenant_id, crm_assert_employee_available và crm_record_first_collection_win; guard vẫn phải được gọi trong service transaction và được kiểm tra lại bằng DB constraint/RLS.

Khi phân giáo viên hoặc tạo/đổi hẹn, service khóa mọi nhân viên liên quan theo id tăng dần rồi gọi crm_assert_employee_available và giữ khóa đến commit. Đổi ca/duyệt phép còn phải duyệt toàn bộ lịch bị ảnh hưởng; helper không tự sửa lịch. Phòng, khách, sức chứa, quyền gói và vai trò chuyên môn phù hợp vẫn cần service kiểm tra. Trước áp dụng yêu cầu gói gọi crm_assert_request_applicable rồi kiểm tra lại chính sách và ghi quyền/change/request trong cùng transaction.

Ranh giới bảo mật: crm_app là danh tính kỹ thuật của backend tin cậy, không phải tài khoản DB cấp cho Sale/PT. GUC tenant/user có thể được đổi bởi bên nắm DB credentials; RLS không thay bước xác thực Spring. Runtime có DML để command service hoạt động, nên RLS không chặn tự nâng quyền trong cùng tenant nếu backend expose generic SQL/CRUD sai quyền. Phải dùng DTO allowlist, command có kiểm quyền, actor lấy từ principal, không expose SQL console. Helper won/request đã đối chiếu actor với crm.user_id; các thao tác audit, account, quyền, xác nhận tiền và sửa dữ liệu đã chốt vẫn cần service bảo vệ. Native query không được dùng để bỏ qua command.

### 6.3. Những giới hạn đã xác minh trong frontend hiện tại

Frontend hiện có nền tảng role đơn giản và các màn hình vận hành VFL, nhưng chưa phải implementation đầy đủ của 67 function:

- vfl-web/src/lib/auth/types.ts dùng UserProfile.role scalar, trong khi DB target cho phép nhiều role theo tenant/branch.
- vfl-web/src/lib/auth/permissions.ts dùng thứ hạng client ctv, staff, coach, leader, accountant, manager, director, ceo và locations/allLocations; đây chỉ là adapter UI, không được dùng để authorize server.
- vfl-web/src/components/shell/navigation.ts ẩn/hiện menu theo minRole; ẩn menu không thay thế RLS và permission check.
- vfl-web/src/lib/auth/capabilities.ts là capability matrix phía client; cần map sang permission catalog/tenant role sau khi backend có thật.
- Các màn hình hiện có gồm member, nhân viên, booking, POS, hợp đồng và báo cáo tổng quan; chưa có đầy đủ customer/lead pipeline, customer owner history, activity không-lead, consultation calendar, unified employee availability, membership request approval và tenant administration.
- vfl-web/src/lib/i18n/vi.json và en.json ghi payroll là chưa gồm trong mô tả màn hình nhân viên; v3 vẫn giữ HR/lương ở Phase 1 theo yêu cầu, nên UI/API phải cập nhật trước khi nghiệm thu HR08–HR10.
- Mapping UI hiện tách member status theo màn hình; target phải hiển thị riêng hồ sơ member và trạng thái từng membership.

Không sửa frontend trong việc tạo tài liệu này. Những điểm trên là backlog tích hợp, không phải lý do giảm phạm vi function.

## 7. Review findings đã xử lý

| Finding | Khoảng thiếu trong v2/DB hiện tại | Cách v3 xử lý |
|---|---|---|
| Owner và activity | Customer chưa có owner theo CLB; lead chỉ có owner hiện tại; activity bắt buộc lead. | CRM04/CRM09, customer_care_assignments, lead_owner_history, customer-first activity. |
| Won theo khoản thu đầu tiên | Lead chỉ có stage hiện tại; chưa lưu payment/order nguồn và history. | CRM07 handler transaction/idempotent, lead_stage_history, won fields. |
| Free/member/package approval | membership_changes là applied history, thiếu pending request; free chưa có approval. | MEM03/MEM10, membership_change_requests, apply riêng. |
| Unified availability | Shift, leave, teaching, consultation và private busy chưa tổng hợp; appointment thiếu end/status. | HR11, consultation_appointments, employee_busy_blocks, v_employee_calendar. |
| Offboarding | Có end_date/status nhưng chưa bàn giao owner, work và lịch tương lai. | HR01 offboarding workflow, reassignment và deactivation checklist. |
| UI/DB state mismatch | Frontend role scalar; member status khác membership status; payroll text chưa khớp scope. | Adapter contract, RBAC server authority, separate status, payroll UI backlog. |
| Credit theo installment | v_installment_balance chỉ trừ installment allocations. | FIN04/FIN05 + installment_credit_allocations và view mới. |
| SaaS isolation | DB v1 chưa có tenant/context/RLS. | tenants, tenant_id everywhere, composite FK, RLS, tenant-scoped cache/job/export. |

## 8. Migration và cách dùng artifact

Chỉ chọn một trong hai đường triển khai cho mỗi database. Không chạy cả fresh schema và upgrade migration trên cùng database.

### 8.1. Database mới

1. Tạo PostgreSQL 15+; migration operator cần quyền tạo schema/object, extension btree_gist và nhóm role crm_app.
2. Export CRM_Phase_1_v2.dbml thành PostgreSQL SQL rồi áp dụng trên database trống.
3. Trích **chỉ SECTION B đến END SECTION B** trong CRM_Phase_1_v2_migration.sql, chạy trong BEGIN/COMMIT. Phần này bổ sung RLS, helper, trigger, exclusion, partial index, views, grants và tenant VFL; DBML đơn lẻ chưa đủ.
4. Operator provision login runtime riêng NOSUPERUSER/NOBYPASSRLS, cấp nhóm crm_app; seed danh mục permission và tài khoản quản trị VFL có kiểm soát. Quyền nền tảng không nằm trong account CLB.
5. Chạy kiểm tra cấu trúc, RLS và quyền server rồi mới mở API.

Không chạy SECTION A trên database đã export từ DBML v2. Không chạy SQL bổ sung v1 trên database v2. Trong project Spring Boot, đóng gói đường cài đặt đã chọn thành migration Flyway hoặc Liquibase có version/checksum; đợt thiết kế này chưa thêm migration runner vào pom.xml.

### 8.2. Nâng cấp từ database v1

Baseline v1 là CRM_Phase_1.dbml cộng CRM_Phase_1_bo_sung_PostgreSQL.sql đã được áp dụng theo đúng thứ tự. Backup và kiểm tra row counts trước upgrade.

1. Chạy CRM_Phase_1_v2_migration.sql một lần trong transaction/batch được thiết kế cho môi trường phù hợp.
2. Tạo tenant VFL và backfill toàn bộ dòng cũ về tenant đó trong cùng migration; không để tenant mặc định tự động cho bản ghi mới.
3. Giữ ID và dữ liệu quan hệ cũ, thêm FK ghép tenant và khôi phục index theo thiết kế v2. Baseline phải đúng v1; nếu đã có tùy biến schema/index/view riêng thì review migration riêng trước, không áp dụng mù quáng.
4. Tạo quan hệ khách–CLB từ dữ liệu đã quan sát; activity cũ lấy customer/branch từ lead. Không suy assignee từ actor và không tự tạo thời lượng hẹn. Owner/stage lead hiện tại được ghi snapshot có is_migration_snapshot=true tại lúc migration; won cũ không được bịa thời gian hoặc chứng từ chuyển đổi.
5. Giữ user_branch_roles theo CLB. tenant_user_roles ban đầu trống, chỉ operator cấp rõ ràng; không tự suy quyền toàn tenant từ nhiều quyền CLB.
6. Rebuild reporting views, installment balance và RLS; chạy acceptance queries.

Không chạy lại supplement SQL cũ sau migration v2. Migration nhận diện tenants đã tồn tại và dừng khi chạy lặp. Công cụ triển khai Spring phải quản lý version/checksum riêng.

**Nợ cũ có credit issued:** nếu credit đã từng được trừ trực tiếp vào amount_due, phải đối soát từ chứng từ gốc. Hai TEMP staging tables được mô tả ở đầu SQL: crm_v2_legacy_installment_originals chứa nghĩa vụ gốc của mọi đợt ở đơn bị ảnh hưởng; crm_v2_legacy_installment_credits chứa phân bổ credit item/đợt/người xác nhận. Tạo và nạp staging đã kiểm tra trên cùng connection trước chạy migration. Thiếu/sai dữ liệu thì rollback toàn bộ; không tự đoán đợt giảm. Khôi phục nghĩa vụ gốc có audit, sau đó chỉ trừ credit qua bảng phân bổ.

### 8.3. Giữ dữ liệu và rollback

ID và liên kết cũ được giữ. Bảng history/ledger/payment/payroll không bị xóa. Operator lưu row counts/hash đối soát trước/sau cùng log của migration runner; SQL không tự tạo báo cáo vận hành này. Kiểm thử tự động nằm trong .design-tools. Lỗi trong migration rollback transaction; sau khi đã vận hành dữ liệu mới, phục hồi theo backup/forward-fix được diễn tập, không xóa tenant để hoàn tác.

## 9. Acceptance tests — một test tối thiểu cho từng function

Mỗi test chạy với tenant VFL và một tenant giả lập khác khi phù hợp. Test API phải kiểm tra server authorization, tenant context, transaction và audit; UI smoke test chỉ là lớp bổ sung.

| ID | Given / When | Then |
|---|---|---|
| CRM01 | Customer đã có PT mua thêm Gym. | Dùng cùng customer/member identity; không duplicate person; dữ liệu tenant khác không xuất hiện. |
| CRM02 | Source detail không thuộc source được chọn. | Server từ chối; source customer và source lead lưu riêng, không ghi đè lịch sử. |
| CRM03 | Lead đổi stage và có payment confirmed. | Stage history append; won chỉ xử lý theo handler; lost bắt buộc reason. |
| CRM04 | Activity tạo cho customer chưa có lead rồi gán assignee. | Lưu được với lead null; work queue đúng branch/owner; actor và assignee tách biệt. |
| CRM05 | Tạo consultation có start/end trùng lịch nhân viên. | Conflict bị từ chối; appointment đủ status/start/end và không tạo session giả. |
| CRM06 | Visitor vào/ra rồi chuyển sang trial. | Visit outcome nối customer/lead; không consume quota; không tạo person mới. |
| CRM07 | Gửi lại event cùng confirmed payment. | Một won transition, một won payment/order nguồn và không nhân member/quyền. |
| CRM08 | Renewal job chạy hai lần cho membership gần hết hạn. | Một opportunity/activity theo khóa source membership; xử lý xong thì đóng đúng. |
| CRM09 | Hai owner customer cùng branch có range overlap. | Constraint/service từ chối; bàn giao có history, actor, effective time và reason. |
| CAT01 | Product retail ngừng bán. | Không bán mới nhưng order/membership/history cũ vẫn truy vấn được. |
| CAT02 | Đổi giá giữa hai order. | Order cũ giữ product version/price snapshot; order mới dùng version hiệu lực. |
| CAT03 | PT package không có access benefit. | Gate không tự cấp access; quota/consume theo benefit đã cấu hình. |
| CAT04 | Product branch list rỗng. | Không hiểu là all branches; grant bị chặn hoặc policy bearer rõ ràng. |
| SAL01 | Payer khác participant. | Order lưu payer/customer và membership participant riêng; FK cùng tenant. |
| SAL02 | Bán pool ticket vô danh tại POS. | Sinh bearer token/visit đúng policy; retail không sinh membership. |
| SAL03 | Discount làm giá âm. | Server từ chối; snapshot discount/gift/lý do hợp lệ được lưu. |
| SAL04 | Contract signed nhưng chưa thu. | Contract hiển thị signed; membership/access không tự active nếu thiếu điều kiện. |
| SAL05 | Một dòng có SALE và PT attribution. | Mỗi group tổng 100%; revenue CLB không cộng đôi; event basis snapshot. |
| SAL06 | Xuất receipt của order tenant A bằng user tenant B. | Bị deny; user đúng tenant đọc được source document/audit. |
| FIN01 | Tạo installment tổng khác obligation. | Server từ chối; thay đổi lịch có history/version. |
| FIN02 | Retry confirm cùng idempotency key. | Một confirmed payment; không nhân tiền. |
| FIN03 | Payment phân bổ khác order hoặc vượt amount. | Bị từ chối; item/installment allocations cộng khớp receipt. |
| FIN04 | Order có issued credit và installment allocations. | Order balance và installment balance cùng phản ánh credit; không báo nợ sai. |
| FIN05 | Credit vượt item hoặc chưa approve. | Không issued; khi issued có installment credit allocation và audit. |
| FIN06 | Refund vượt receipt confirmed. | Bị từ chối; refund hợp lệ giảm cash/credit event nhưng giữ receipt gốc. |
| MEM01 | Member blocked nhưng có membership active. | Hồ sơ blocked chặn quyền theo policy; membership status vẫn hiển thị riêng. |
| MEM02 | Family package 3 người và quantity 3 ticket. | Family một instance ba participant; ticket ba instance/token; grant idempotent. |
| MEM03 | Free package chưa approved hoặc thiếu condition khác. | Không active; approval không bypass debt/contract/other conditions. |
| MEM04 | Đổi PT chăm sóc gói. | Assignment history đổi đúng; không đổi lead owner, attribution hay session teacher. |
| MEM05 | Freeze overlap booking tương lai. | Request ghi nhận; approve xử lý freeze/booking theo policy và không trừ lặp. |
| MEM06 | Renewal và extension cùng gửi cho gói. | Chỉ nhánh đã chọn được áp dụng; không vừa cấp mới vừa cộng hạn. |
| MEM07 | Transfer participant đã có token và booking. | Participant/token/booking tương lai xử lý theo policy; lịch sử cũ không sửa. |
| MEM08 | Cancel membership có refund request riêng. | Dừng quyền/token/booking; cancellation không tự tạo full refund. |
| MEM09 | Ledger grant 12, consume 3, reserve 2. | Balance 9, available 7; correction append-only. |
| MEM10 | CS gửi free_activation rồi manager approve hai lần. | Một request approved, một apply result; retry không nhân quyền; reject có reason. |
| ACC01 | Transfer/revoke token. | Token cũ invalid đúng thời điểm; token mới đúng tenant/participant. |
| ACC02 | Quét lần hai khi visit đang mở. | Không tạo visit thứ hai; attempt có result/reason; consume một lần. |
| ACC03 | Checkout visit hợp lệ. | Đóng đúng visit; không consume thêm; auto-close ghi source nếu được phép. |
| ACC04 | User không có branch scope xem denied attempts branch khác. | Server deny; manager đúng scope thấy denied khác valid visit. |
| SCH01 | Generate series sau khi occurrence đã reschedule. | Không duplicate; occurrence identity giữ nguyên, giờ thực tế lưu riêng. |
| SCH02 | PT có lớp và consultation overlap. | Availability báo busy; assign/đổi staff bị chặn trong transaction. |
| SCH03 | Hai booking tranh quota/seat cuối. | Một transaction thắng; reservation không âm/vượt seat; pending expiry nhả đúng. |
| SCH04 | Waitlist promote khi chỗ trống nhưng member frozen. | Promote re-check thất bại; waitlist không làm mất seat/quota. |
| SCH05 | Đổi session ảnh hưởng nhiều booking. | Conflict hiển thị; đổi/hủy ghi event và xử lý reservation từng booking. |
| SCH06 | Trial không có paid membership. | Có booking/trial outcome/customer journey; không cấp paid quyền ngoài policy. |
| SCH07 | Booking no-show rồi completed retry. | Consume/no-show penalty đúng một lần; show thực học và no-show tách chỉ số. |
| SCH08 | Reopen booking đã consumed. | Reversal một lần, cycle tăng, quota mở lại; earning/payroll impact có audit. |
| HR01 | Employee offboard có customer, lead, session tương lai. | Assignment mới bị chặn; work/session resolve; user deactivate; history/payroll giữ nguyên. |
| HR02 | Đổi ca qua đêm trùng leave/teaching. | Server báo conflict; không commit ca mới khi chưa resolve. |
| HR03 | Attendance thiếu checkout. | Ghi exception cần xử lý; không lấy now ngầm tính lương. |
| HR04 | Sửa attendance sau approval. | Cần correction/approval/audit; payroll chỉ lấy phiên được duyệt. |
| HR05 | Approve leave trùng session. | Policy yêu cầu xử lý session/teacher; unified calendar phản ánh leave approved. |
| HR06 | Compensation rate đổi giữa kỳ. | Payroll chia theo effective range; phiếu khóa không đổi theo rate hiện tại. |
| HR07 | Cùng show tạo earning hai lần. | Unique/idempotency chặn duplicate; reversal/adjustment append-only. |
| HR08 | Tính payroll với earning chưa duyệt. | Chỉ earning/attendance approved vào draft; một slip/employee/period; tenant scoped. |
| HR09 | Payroll locked bị calculate lại. | Bị chặn; adjustment kỳ sau hoặc flow void/rebuild có source handling. |
| HR10 | Ghi hai payment cho cùng payroll. | Tổng paid không vượt payable; reversal không xóa payment confirmed. |
| HR11 | Calendar có shift, leave, class, appointment và busy block. | View union đúng interval, không copy session; attendance không tự tạo busy planned. |
| RPT01 | Tạo target trùng metric/period/scope. | Chặn duplicate; actual đúng basis, target zero không chia. |
| RPT02 | Join order với nhiều allocations/attributions. | Doanh thu/thu/nợ không nhân bản; drill-down về source event. |
| RPT03 | Customer có nhiều membership/booking. | Active member đếm identity đúng; access/no-show/show/trial tách chỉ số. |
| RPT04 | Nhân viên làm nhiều branch trong kỳ. | Payroll report không nhân dòng; phân bổ branch chỉ khi có basis. |
| ADM01 | Platform operator tạo VFL/branch; tenant khác dùng cùng branch code. | Codes độc lập theo tenant; branch không cross-reference. |
| ADM02 | Cùng login tồn tại ở hai tenant. | Login context đúng tenant; disable tenant A không disable tenant B. |
| ADM03 | User chỉ có role branch A gọi branch B hoặc payroll. | Server deny dù client đổi ID/ẩn menu; permitted request ghi audit. |
| ADM04 | Sửa payment/membership/owner. | Audit lưu tenant/actor/entity/action/before-after/request và che secrets; append-only. |
| ADM05 | Đổi setting giữa hai tenant. | Scope/hiệu lực rõ; tenant A không ảnh hưởng tenant B hoặc snapshot cũ. |

## 10. Các business gate cần chốt trước code production

Các câu hỏi này là gate đặc tả, không phải lý do loại bỏ function. Người phụ trách nghiệp vụ phải trả lời trước khi khóa API/constraint tương ứng.

| Gate | Nội dung cần chốt | Function bị ảnh hưởng |
|---|---|---|
| Q01 — Đã chốt | Won tại receipt confirmed đầu tiên amount > 0 của order confirmed; member cấp theo người dùng khi cấp gói; free bắt buộc duyệt và áp dụng, ghi won theo request nguồn. Không hỏi lại mốc này. | CRM03/07, MEM01–03, MEM10 |
| Q02 | Renewal là cấp chu kỳ mới hay extension; trường hợp nào dùng mỗi loại? | CRM08, MEM06, SAL04 |
| Q03 | Cách cộng tháng, ngày bắt đầu, ký hợp đồng, ngưỡng tiền, nợ quá hạn và access block? | CAT02, FIN04, MEM03 |
| Q04 | Family/shared quota, PT/Gym entitlement, bearer ticket và một thẻ dùng nhiều gói? | CAT03/04, MEM02, ACC01 |
| Q05 | Freeze/cancel/upgrade/transfer/no-show, TTL và tiền/quota được quy đổi thế nào; ai override? | MEM05–08, SCH03–08, FIN05/06 |
| Q06 | Renewal reminder trước bao lâu, ai nhận, có auto assignment/SLA ngay Phase 1 không? | CRM04/08/09 |
| Q07 | Sales/commission basis: cash net ex VAT, gross collected, legacy formula hay signed contract? | SAL05, FIN06, HR07, RPT02 |
| Q08 | Công thức lương, shift/leave rules, approval và mức độ cấu hình trong Phase 1? | HR03–10, RPT04 |
| Q09 — Ngoài phạm vi cơ sở | Voucher engine, gateway, e-invoice, tích hợp thiết bị và member portal chưa triển khai. Nếu mở thêm, lập đặc tả tích hợp và DB delta riêng. | SAL03/06, FIN02, ACC, HR03 |
| Q10 | Tenant provisioning, data export/retention, support access và tenant suspension policy khi thương mại hóa? | ADM01–05, RPT, SaaS later |

## 11. Phạm vi triển khai, thứ tự và SaaS giai đoạn sau

Thứ tự đề xuất:

1. Tenant/RLS/RBAC, ADM01–04, customer/branch identity, CAT và HR01 nền.
2. CRM01–05/09, SAL, FIN, MEM gồm MEM10 và ACC để chạy trọn mua → confirmed receipt → grant/approval/activation → sử dụng; chuẩn bị hoàn/điều chỉnh trước vận hành thật.
3. SCH và HR02/05/11 để xử lý lịch lớp/PT/trial, consultation và conflict.
4. Hoàn thiện CRM06/07/08 và renewal reminder; các sự kiện CRM07 của bước bán phải có từ bước 2.
5. HR03–10, RPT và các báo cáo đối soát.

Không xây trong đợt này:

- billing SaaS, subscription plan của nền tảng, self-signup, payment thu phí CRM;
- marketplace hoặc custom tenant workflow;
- voucher/promotion engine đầy đủ;
- hóa đơn điện tử, gateway, RFID/time-clock integration;
- customer mobile app;
- inventory/equipment/maintenance ERP;
- auto lead assignment nâng cao và leave accrual engine nếu Q chưa chốt.

Khi thương mại hóa, bổ sung platform domain riêng gồm tenant plan, feature entitlement, usage meter, invoice, subscription/payment provider, suspension/grace period và platform support role. Các bảng đó không được trộn với order/payment dùng để bán membership của CLB.

## 12. Bộ bàn giao

Tài liệu/artefact mục tiêu trong D:\Work\VFL CRM:

- CRM_Phase_1_Function_Definition_v3.md — tài liệu này, 67 function, review findings, API/RBAC, migration path và acceptance tests.
- CRM_Phase_1_v2.dbml — DBML target có tenant và các delta ở mục 5.
- CRM_Phase_1_v2_migration.sql — upgrade từ baseline v1 + supplement.

Bản v1/v2 hiện tại được giữ để đối chiếu. V3 chưa sửa application và chưa chạy migration trên dữ liệu thật. Kết quả test DB ở mục 17; acceptance matrix mục 9 là tiêu chí cho ứng dụng Spring/frontend khi triển khai, không phải tuyên bố tất cả function đã chạy.

## 13. Đối chiếu CRM nguồn mở và quyết định áp dụng

Khảo sát ngày 08/09/2026 trên repository Krayin nhánh 2.2, tài liệu người dùng Krayin 2.x và tài liệu chính thức EspoCRM. Tài liệu kiến trúc Krayin 1.x chỉ dùng để tham khảo cách chia module, không coi là mô tả chính xác API phiên bản 2.2. Các quyết định VFL dưới đây là thiết kế đề xuất theo nghiệp vụ đã chốt; không phải chức năng được sao chép hoặc đã chạy trong project.

Krayin dùng Laravel/PHP và Vue, có cách tổ chức module và custom attributes. README giới thiệu Multi Tenant SaaS qua một sản phẩm riêng; vì vậy không lấy sự tồn tại của liên kết đó làm bằng chứng rằng core nguồn mở đã đáp ứng PostgreSQL RLS của VFL. Backend VFL tiếp tục dùng Java Spring Boot. [Repository Krayin](https://github.com/krayin/laravel-crm).

| Mẫu tham khảo và bằng chứng | Áp dụng vào VFL | Function / mức đáp ứng DB |
|---|---|---|
| Lead có nguồn, loại, người phụ trách và pipeline. [Krayin Leads](https://docs.krayincrm.com/2.x/lead/leads.html) | Danh sách và Kanban dùng chung bộ lọc CLB, owner, nguồn, loại cơ hội, trạng thái. Card hiển thị khách, nhu cầu và lần chăm sóc tiếp theo từ dữ liệu hiện có. | CRM03/04/05; dùng leads và lịch sử. Không thêm 1 function chỉ vì có cách hiển thị Kanban. |
| Lead model liên kết person, products, activities và quotes. [Lead model 2.2](https://raw.githubusercontent.com/krayin/laravel-crm/2.2/packages/Webkul/Lead/src/Models/Lead.php) | Customer là hồ sơ người; lead là cơ hội bán trong CLB. Một customer có nhiều cơ hội hợp lệ; không tạo customer mới mỗi lần tái tục. | CRM01/03/08; dùng customer_id. Giá trị dự kiến, ngày dự kiến chốt và báo giá độc lập chưa được coi là trường sẵn có. |
| Activity có loại việc và khoảng lịch; xem danh sách hoặc lịch. [Krayin Activities](https://docs.krayincrm.com/2.x/activity/activities.html) | Một màn hình việc cần làm, nhưng phân biệt việc chăm sóc có hạn và hẹn tư vấn chiếm thời gian nhân viên. | CRM05, HR11; lead_activities + consultation_appointments, không gán thời lượng giả cho activity cũ. |
| Activity model có quan hệ với người và lead; lead_activities trong Krayin là bảng nối. [Activity model 2.2](https://raw.githubusercontent.com/krayin/laravel-crm/2.2/packages/Webkul/Activity/src/Models/Activity.php) | Timeline khách tổng hợp các bản ghi được phép đọc. VFL lead_activities là bản ghi hoạt động thực, không chuyển thành bảng nối chỉ vì trùng tên. | CRM01/05; bắt buộc customer, lead tùy chọn, người được giao tách người thực hiện. |
| Có quyền theo hành động, phạm vi own/team/all và quyền trường dữ liệu. [EspoCRM Roles](https://docs.espocrm.com/administration/roles-management/) | VFL định nghĩa phạm vi own/branch/tenant; tách xem, sửa, phân công, duyệt, xuất và xem trường nhạy cảm. Không tự thêm thực thể team. | ADM02/03; role và assignment hiện có, server thực thi phạm vi và field masking. |
| Sales phân biệt lead/contact/opportunity và có Kanban. [EspoCRM Sales](https://docs.espocrm.com/user-guide/sales-management/) | Giữ thuật ngữ VFL: customer là người, leads là cơ hội; won là kết quả bán, không phải chỉ số tiền thu hay trạng thái gói. | CRM03/07, RPT02; không áp dụng máy móc thao tác convert thành hồ sơ người thứ hai. |
| Lịch và danh sách hoạt động giúp xem việc sắp tới. [EspoCRM Activities](https://docs.espocrm.com/user-guide/activities-and-calendar/) | Lịch nhân viên có bộ lọc CLB/loại buổi và liên kết nguồn; màn hình khách chỉ thấy nội dung phù hợp quyền. | HR11/SCH; đọc v_employee_calendar, không nhân bản session. |
| Lịch làm việc có giờ làm và ngoại lệ. [EspoCRM Working Time](https://docs.espocrm.com/user-guide/working-time-calendar/) | Ca là thời gian có thể làm; phép và lịch bận loại trừ khả dụng. VFL thống nhất khoảng [bắt đầu, kết thúc), không sao chép quy tắc ngày kết thúc inclusive của hệ tham khảo. | HR02/05/11; ca qua đêm và múi giờ CLB phải được kiểm thử. |
| Settings mô tả pipeline, nguồn, loại, workflow, biểu mẫu và tags. [Krayin Settings](https://docs.krayincrm.com/2.x/settings/) | Phase 1 chỉ cấu hình những danh mục đã có schema và quyền tương ứng. Pipeline tùy biến, tags, webform và workflow builder là backlog mở rộng. | ADM05; chưa có đầy đủ bảng metadata/phiên bản/điều kiện để tuyên bố hỗ trợ các builder. |
| Chia package theo miền nghiệp vụ. [Krayin Packages 1.x](https://devdocs.krayincrm.com/1.x/architecture/packages.html) | Chia module logic Spring theo miền, có service sở hữu quy tắc và repository; giao dịch mua–thu–cấp gói vẫn cần tính nguyên tử. | Kiến trúc triển khai; không chuyển PHP sang Java từng class, chưa cần microservices. |

Không áp dụng ngay: nhiều pipeline do tenant tự thiết kế, custom fields, dự báo doanh số có xác suất, quotation độc lập, email parsing, workflow kéo thả và tự động phân công nâng cao. Các phần này cần DB delta, quyền, kiểm thử và quyết định phạm vi riêng. Riêng trường tùy biến có thể tham khảo [Krayin Custom Attributes](https://devdocs.krayincrm.com/1.x/custom-attributes/uses.html), nhưng tenants.settings không thay thế một hệ thống metadata có kiểu, validation và index.

Phần phải thiết kế riêng cho CLB gồm gói/quyền sử dụng, bảo lưu, chuyển nhượng, family quota, PT/lớp, check-in, lịch bận, chấm công, lương và tenant isolation. Không có kết luận rằng các CRM tham khảo đã giải quyết đầy đủ các nghiệp vụ này.

## 14. Đặc tả các luồng vận hành chính

Các use case bổ sung độ chi tiết cho 67 function ở trên, không tăng số function. Các endpoint dưới đây là hợp đồng đề xuất cho Spring Boot, chưa phải endpoint đã triển khai. Mọi bước ghi dùng tenant và actor từ principal; ID hợp lệ về cú pháp vẫn phải qua kiểm tra phạm vi.

### UC01 — Tiếp nhận khách và mở cơ hội

**Tác nhân:** Sale hoặc CS có quyền CRM01/03 tại CLB. **Đầu vào:** tên/thông tin liên hệ, CLB, nguồn, nhu cầu, loại cơ hội, owner nếu có quyền phân công. **Điều kiện:** tenant/CLB đang hoạt động; owner còn làm việc và được phân công tại CLB.

1. Tìm khách trong phạm vi được phép theo tên, số điện thoại hoặc mã. Điện thoại trùng chỉ cảnh báo và cho chọn hồ sơ; không tự gộp vì có thể là số dùng chung.
2. Chọn hồ sơ sẵn có hoặc tạo customer. Thêm quan hệ customer_branches nếu chưa có; không sao chép hồ sơ sang CLB thứ hai.
3. Tạo lead gắn customer, CLB và loại cơ hội. Renewal phải chỉ rõ gói nguồn; chặn cơ hội đang mở bị trùng cùng mục đích theo constraint.
4. Ghi lịch sử stage và owner theo thời điểm thao tác; owner cơ hội và owner chăm sóc khách là hai quan hệ khác nhau.
5. Nếu nhập việc tiếp theo, tạo activity gắn cùng customer/CLB; lead có thể được liên kết. Không tạo member ở bước này.

**Kết quả:** màn hình hồ sơ khách mở cơ hội vừa tạo, có người phụ trách và việc tiếp theo nếu đã nhập. **Ngoại lệ:** khách ngoài phạm vi trả 404; owner không hợp lệ trả lỗi nghiệp vụ; trùng điện thoại không phải lỗi unique. Tạo customer riêng trước khi tạo lead phải hiển thị được nếu bước sau thất bại, tránh gọi lại rồi nhân đôi khách.

**Dữ liệu/API:** customers, customer_branches, leads, lead_owner_history, lead_stage_history; POST /api/v1/customers và POST /api/v1/leads. **Nghiệm thu:** cùng một người mua tại hai CLB trong tenant dùng một customer, hai quan hệ CLB; người dùng tenant khác không tìm thấy người đó qua API.

### UC02 — Việc cần làm, chăm sóc và hẹn tư vấn

**Tác nhân:** nhân viên được giao hoặc quản lý có quyền. **Đầu vào:** customer, CLB, loại việc, hạn xử lý, người được giao; nếu đặt hẹn thêm starts_at/ends_at, employee và phòng tùy chọn.

1. Màn hình “Việc của tôi” hiển thị activity open/in_progress theo người được giao, chia quá hạn/hôm nay/sắp tới; activity không có scheduled_at vào nhóm chưa có hạn.
2. Quá hạn nghĩa là scheduled_at nhỏ hơn thời điểm hiện tại và việc chưa completed/cancelled. “Hôm nay” tính theo múi giờ CLB; không dùng ngày UTC để chia nhóm.
3. Nhân viên ghi kết quả chăm sóc và chuyển trạng thái. Người thực hiện lấy từ phiên thao tác; không ghi đè người được giao bằng người thực hiện.
4. Khi khách đồng ý tư vấn, service kiểm tra lịch rảnh, khóa tài nguyên và tạo consultation_appointments. Nếu gắn activity/lead, customer và CLB phải trùng.
5. Hoàn thành hẹn ghi kết quả; no_show/cancelled không mặc nhiên chuyển lead lost. Tạo việc theo dõi mới là hành động riêng, có thể được đề xuất trên giao diện.

**Kết quả:** timeline khách có hoạt động dù không có lead; lịch nhân viên có đúng một nguồn tư vấn. **Ngoại lệ:** trùng lịch trả 409 kèm khoảng xung đột được phép xem; lịch bận riêng chỉ báo “bận”, không lộ lý do.

**Dữ liệu/API:** lead_activities, consultation_appointments, v_employee_calendar; POST /api/v1/customers/{id}/activities, POST /api/v1/consultation-appointments. **Nghiệm thu:** chăm sóc khách chưa có cơ hội thành công; cuộc gọi có hạn không tự khóa lịch PT; hai hẹn đồng thời trùng nhân viên chỉ một giao dịch được chấp nhận sau khi kiểm thử trên PostgreSQL nhiều kết nối.

### UC03 — Chốt bán, cấp hội viên và kích hoạt gói

**Tác nhân:** Sale lập đơn, thu ngân xác nhận khoản thu, người có quyền cấp/duyệt gói. **Điều kiện:** đơn confirmed, giá và quyền sử dụng có snapshot; actor có đúng quyền hành động.

1. Service khóa lead và order theo thứ tự thống nhất, xác nhận receipt dương với chứng từ và khóa chống lặp.
2. Gọi crm_record_first_collection_win trong cùng transaction; helper ghi nguồn won đầu tiên, không tạo lại lịch sử khi retry.
3. Khi cấp gói cho người sử dụng đã xác định, tìm hoặc tạo member của customer trong tenant và tạo quyền theo dòng đơn. Không dùng người trả tiền thay cho người tham gia nếu khác nhau.
4. Đánh giá chính sách kích hoạt riêng. UI hiển thị trạng thái hồ sơ member và trạng thái từng membership ở hai vị trí khác nhau.
5. Nếu gói miễn phí, đi qua MEM10: requested → approved → applied. Kiểm tra phiên bản gói trước áp dụng; crm_record_free_activation_win dùng request đã áp dụng làm chứng từ nguồn, không tạo receipt giả.

**Kết quả:** lịch sử cơ hội ghi đúng nguồn, quyền sử dụng cấp một lần. **Ngoại lệ:** chưa có thu hợp lệ không được ép paid won bằng kéo Kanban; miễn phí chưa duyệt không kích hoạt; vé vô danh không tạo member. Hoàn tiền về sau ghi nghiệp vụ hoàn, không xóa sự kiện won đã xảy ra.

**API:** POST /api/v1/payments/{id}/confirm, POST /api/v1/membership-change-requests/{id}/approve và /apply. **Nghiệm thu:** cùng khóa chống lặp trả cùng kết quả; cùng khóa nhưng payload khác trả 409; retry xác nhận/áp dụng không nhân đôi lịch sử won, member hoặc entitlement. Server phải thực hiện giao dịch cấp quyền; các SQL helper không tự thay thế toàn bộ service này.

### UC04 — Bàn giao khách và nhân viên nghỉ việc

**Tác nhân:** quản lý CLB/tenant hoặc HR theo quyền. **Đầu vào:** nhân viên cũ, thời điểm bàn giao, người nhận theo CLB, danh sách công việc/lịch cần xử lý.

1. Lập danh sách customer owner, lead owner, activity chưa hoàn thành, ca và session/hẹn tương lai. Chỉ hiển thị dữ liệu thuộc phạm vi quản lý.
2. Kiểm tra người nhận đủ vai trò nghề nghiệp, còn làm việc, có quyền tại CLB và không xung đột lịch được chuyển.
3. Đóng khoảng hiệu lực owner cũ tại T, mở owner mới tại T; khoảng [from,until) không chồng nhau. Lead ownership và customer care được bàn giao riêng.
4. Reassign hoặc hủy có lý do từng công việc/lịch; không xóa lịch cũ để che xung đột. Với thao tác hàng loạt, hiển thị kết quả từng mục và giữ trạng thái chưa hoàn tất nếu còn mục lỗi.
5. Chỉ xác nhận hoàn tất offboarding khi không còn nghĩa vụ tương lai chưa xử lý; vô hiệu tài khoản tại thời điểm có hiệu lực. Giữ employee, doanh số, công, lương và actor lịch sử.

**Kết quả:** khách và lịch có người tiếp nhận, báo cáo lịch sử vẫn ghi nhân viên cũ. **Ngoại lệ:** không có người nhận thì ghi rõ hạng mục còn tồn và yêu cầu quản lý xử lý, không âm thầm chuyển cho admin.

**Dữ liệu:** customer_care_assignments, lead_owner_history, lead_activities, employee_shifts, consultation_appointments và nguồn buổi dạy. **Nghiệm thu:** hai lệnh bàn giao customer/CLB đồng thời không tạo hai owner chính; tắt user không cascade-delete payroll hoặc sales attribution. Chưa có bảng workflow offboarding tổng quát: Phase 1 service tổng hợp danh sách từ nguồn và audit các hành động, không tuyên bố có workflow builder lưu case riêng.

### UC05 — Đổi ca, xin phép và xử lý xung đột

**Tác nhân:** quản lý xếp ca, nhân viên xin phép, người có quyền duyệt. **Điều kiện:** thời gian có offset, ends_at > starts_at, nhân viên thuộc CLB và khoảng làm việc hợp lệ.

1. Hiển thị ca là khoảng có thể làm; phép approved, session, tư vấn và busy block là khoảng bận. Nghỉ thực tế để tính công được xử lý ở nghiệp vụ attendance.
2. Khi thêm/đổi lịch chiếm nhân viên, service khóa employee và kiểm tra crm_assert_employee_available; khi nhiều nhân viên, khóa theo ID tăng dần để giảm deadlock.
3. Khi đổi ca hoặc duyệt phép, kiểm tra ngược các lịch đã tồn tại trong khoảng bị ảnh hưởng. Helper kiểm tra tạo hẹn không tự thay thế bước kiểm tra ngược này.
4. Quản lý chọn chuyển người, đổi giờ hoặc hủy từng lịch xung đột theo quyền/chính sách, rồi kiểm tra lại trước commit. Không có tùy chọn “bỏ qua” làm hai lịch chồng nhau.
5. Kiểm tra thêm phòng, sức chứa, khách, quota và điều kiện gói theo loại buổi; kiểm tra nhân viên rảnh không chứng minh tất cả tài nguyên đều khả dụng.

**Kết quả:** lịch tổng hợp cập nhật từ nguồn, có audit lý do thay đổi. **Nghiệm thu:** ca 22:00–06:00 hôm sau hợp lệ; buổi kết thúc 10:00 không xung đột buổi bắt đầu 10:00; phép pending chưa tự chặn như phép approved; thao tác đồng thời phải kiểm thử hai connection thật.

### UC06 — Tái tục và yêu cầu thay đổi gói

**Tác nhân:** Sale/CS chăm sóc, quản lý duyệt. **Đầu vào:** gói nguồn, loại renewal/extension/upgrade/transfer/cancellation và thông tin bắt buộc theo loại.

1. Danh sách sắp hết hạn lấy gói, khách, CLB và owner có hiệu lực; chỉ tính mốc đã có dữ liệu, không suy đoán ngày kích hoạt còn thiếu.
2. Mở cơ hội renewal có source_membership_id; hoặc gửi yêu cầu thay đổi gói đúng loại, không sửa trực tiếp ngày hết hạn bằng CRUD chung.
3. Request lưu người gửi, lý do, nội dung đề xuất có kiểu và expected_membership_updated_at. Transfer chỉ rõ old_participant_id/new_customer_id; upgrade có target_product_version_id; extension có proposed_valid_until.
4. Người duyệt xem tác động quyền sử dụng và tiền theo chính sách đã chốt. Khi áp dụng, khóa request/gói và gọi crm_assert_request_applicable; nếu gói đã đổi phải đánh giá lại, không áp dụng đề xuất lỗi thời.
5. Ghi kết quả áp dụng và nguồn giao dịch liên quan trong cùng transaction; gửi lại request không được áp dụng thêm lần nữa.

**Nghiệm thu:** gói có request requested/approved không nhận thêm request mở trái constraint; rejected không đổi quyền; đổi người dùng chỉ ảnh hưởng đúng participant. Cách quy đổi tiền/quota khi nâng gói và phân biệt renewal/extension vẫn chịu gate Q02/Q05, không tự đặt công thức.

## 15. Đặc tả giao diện, quyền và hợp đồng Spring Boot

### 15.1. Các màn hình dùng chung

| Màn hình | Nội dung bắt buộc | Hành vi và giới hạn |
|---|---|---|
| Hồ sơ khách | Thông tin chung, CLB liên quan, owner theo CLB, cơ hội, timeline, gói và lịch được phép xem | Một customer trong tenant; tab ẩn không thay thế kiểm tra API. Không lộ dữ liệu CLB khác chỉ vì cùng customer. |
| Pipeline | List/Kanban, bộ lọc dùng chung, số cơ hội theo stage, người phụ trách, việc tiếp theo | Chuyển stage gọi command và ghi history; won không là thao tác kéo tự do. Không hiển thị forecast tiền nếu DB chưa có cơ sở. |
| Việc cần làm | Người được giao, customer, lead nếu có, hạn, trạng thái, liên kết hẹn | Phân biệt hoàn thành công việc và hoàn thành hẹn; next activity là thời điểm nhỏ nhất trong các việc mở có hạn và được phép xem. |
| Lịch nhân viên | Ngày/tuần, múi giờ, CLB, nguồn buổi, khoảng rảnh/bận | Có liên kết nguồn khi được phép; lịch bận riêng chỉ lộ khoảng bận. Kết quả tìm lịch rảnh phải kiểm tra lại khi ghi. |
| Hàng đợi duyệt | Loại request, người gửi, gói, đề xuất, phiên bản và quyết định | Tách approve/reject/apply; quyết định có lý do. Không dùng nút “Lưu” chung để đổi trạng thái tùy ý. |
| Đơn và khoản thu | Tổng nghĩa vụ, thu/hoàn, giảm trừ, nợ từng đợt, chứng từ nguồn | Drill-down tới nguồn; không cộng các join nhiều-nhiều làm nhân số tiền. |

### 15.2. Ma trận quyền đề xuất để chốt cấu hình vai trò

Role nghề nghiệp Sale/PT/CS không tự cấp quyền phần mềm. Các quyền dưới đây là cấu hình khởi điểm; server phải kiểm tra role assignment có hiệu lực và phạm vi từng bản ghi. “Own” được xác định bằng owner/assignee của đúng loại dữ liệu, không chỉ created_by.

| Vai trò phần mềm | Phạm vi thường dùng | Hành động được cấp theo cấu hình | Không tự suy ra quyền |
|---|---|---|---|
| Sale | Cơ hội được giao và khách liên quan tại CLB được cấp | Chăm sóc, mở cơ hội, lập đơn theo quyền | Xác nhận thu, sửa lương, duyệt gói miễn phí, xuất toàn tenant |
| CS/lễ tân | CLB được cấp | Hồ sơ phục vụ, hẹn, check-in, gửi yêu cầu gói | Duyệt yêu cầu do mình gửi hoặc thay đổi giao dịch đã khóa nếu chưa được cấp quyền riêng |
| PT | Lịch/buổi và khách được phân công | Xem lịch, ghi kết quả buổi theo quyền | Xem toàn bộ thu nhập nhân viên khác hoặc toàn bộ thông tin tài chính khách |
| Quản lý CLB | Branch | Phân công, xử lý lịch, duyệt trong hạn mức cấu hình | Truy cập CLB ngoài assignment hoặc tenant khác |
| HR/payroll | Branch hoặc tenant được cấp rõ | Hồ sơ nhân sự, công, tính/duyệt/chi lương theo phân nhiệm | Quyền quản trị nền tảng hoặc đọc mọi khách chỉ vì làm HR |
| Quản trị tenant | Tenant hiện tại | Cấu hình tenant, CLB, user/role theo quyền | BYPASSRLS hoặc quản lý doanh nghiệp khác |

Quyền export, xem số điện thoại đầy đủ, xem lương, approve và apply là quyền riêng cần khai báo; không suy ra từ read/update. DTO phản hồi phải bỏ trường không được xem ở server. Với danh sách, tìm kiếm, bộ đếm và dashboard, áp dụng cùng predicate quyền trước phân trang/tổng hợp. Khi hỗ trợ tìm khách liên CLB để tránh trùng, chỉ trả bộ thông tin tối thiểu được cấp quyền tra cứu; không mở toàn timeline.

### 15.3. Quy ước API và transaction

- API dưới /api/v1; dùng command riêng cho confirm, approve, apply, transfer và cancel. Không expose repository CRUD cho bảng giao dịch, role hoặc lịch sử.
- Không nhận tenant_id, actor, approved_by hoặc applied_at làm căn cứ quyền. Tenant/actor lấy từ principal đã xác thực; DTO có các trường này phải từ chối hoặc bỏ qua theo contract nhất quán. Đăng nhập dùng mã tenant để chọn đơn vị rồi xác thực tài khoản, không coi mã tenant là bí mật hay bằng chứng quyền.
- Input thời gian dùng ISO-8601 có offset, lưu timestamptz; response giữ offset rõ ràng. Tiền dùng BigDecimal và currency, không dùng float; rounding theo chính sách đã chốt.
- Command chống lặp nhận Idempotency-Key; khóa có phạm vi tenant và loại thao tác. Cùng key/payload trả kết quả cũ, khác payload trả 409. Schema hiện có key theo từng nghiệp vụ; bảng idempotency tổng quát và kho response nếu cần phải bổ sung riêng, không tuyên bố đã có.
- Quyền và validation phải chạy cùng transaction nghiệp vụ. Đặt crm.tenant_id/crm.user_id transaction-local trên đúng connection JPA. Connection trả về pool không được giữ ngữ cảnh transaction trước. Tắt Open Session in View và tránh query lazy ngoài transaction đã có context.
- Các tác vụ gửi thông báo/file/export chạy sau commit hoặc theo cơ chế delivery có retry được thiết kế riêng. Chưa có outbox tổng quát trong DBML: nếu cần bảo đảm giao sự kiện thì thêm bảng, worker và test trước tích hợp, không chỉ gọi async rồi coi là bảo đảm.

| Tình huống | HTTP / code đề xuất | Phản hồi |
|---|---|---|
| Chưa đăng nhập | 401 / UNAUTHENTICATED | Không trả dữ liệu nghiệp vụ |
| Không có quyền hành động trong phạm vi thấy được | 403 / FORBIDDEN | Thông báo hành động không được phép |
| ID không tồn tại hoặc nằm ngoài phạm vi được đọc | 404 / RESOURCE_NOT_FOUND | Không tiết lộ tenant/CLB sở hữu ID |
| Dữ liệu đầu vào sai kiểu/khoảng thời gian | 400 / VALIDATION_ERROR | Lỗi theo trường, không lộ SQL |
| Lịch trùng hoặc phiên bản gói cũ | 409 / SCHEDULE_CONFLICT hoặc STALE_MEMBERSHIP | Cho tải lại; chỉ trả chi tiết xung đột được phép xem |
| Trạng thái không cho phép thao tác | 409 / INVALID_STATE | Trạng thái hiện tại trong phạm vi được phép |
| Policy chưa đáp ứng | 422 / POLICY_NOT_SATISFIED | Điều kiện cần đáp ứng, không tự chọn công thức thay người dùng |

Response lỗi có code, message, fieldErrors nếu có, requestId; không trả SQL, stack trace hoặc nội dung lịch bận riêng. Deadlock/serialization chỉ retry có giới hạn cho command an toàn và có chống lặp; lỗi constraint phải được chuyển thành lỗi nghiệp vụ phù hợp.

### 15.4. Phân chia module khi triển khai

Project backend là D:\Work\VFL CRM\crm. Đề xuất modular monolith Spring Boot với các miền identity/tenant-access, customer-lead, catalog, sales-finance, membership-access, scheduling, workforce-payroll, reporting-audit. Đây là ranh giới trách nhiệm, chưa phải package đã tạo.

Service chịu trách nhiệm quyền và giao dịch; repository chỉ truy vấn dữ liệu; controller nhận DTO và không quyết định tenant từ payload. Module reporting đọc view/projection có quyền, không tự cập nhật giao dịch nguồn. Các thao tác nhiều miền như xác nhận thu và won có transaction điều phối rõ. Nếu frontend hiện còn giả định .NET/mock API, cần thay adapter khi triển khai hợp đồng Spring; đợt này chưa sửa frontend.

## 16. Truy vết yêu cầu, chỉ số và thứ tự nghiệm thu

| Nhu cầu vận hành | Function | Use case / bằng chứng nghiệm thu |
|---|---|---|
| Khách chung giữa các CLB, không trùng người mỗi cơ hội | CRM01/03/09 | UC01/04; unique theo tenant và owner không chồng |
| Chăm sóc không bắt buộc có lead | CRM05 | UC02; customer bắt buộc, lead nullable |
| Pipeline phản ánh sự kiện bán có chứng từ | CRM03/07, FIN01/02 | UC03; receipt/request nguồn và retry |
| Member khác gói, miễn phí phải duyệt | MEM01/02/03/10 | UC03/06; trạng thái riêng và version check |
| Lịch chung giữa Sale/PT/lớp/phép/busy | HR02/05/11, SCH | UC02/05; nhiều connection, ca qua đêm |
| Nhân viên nghỉ việc vẫn giữ lịch sử | HR01, CRM04/09, HR11 | UC04; xử lý việc tương lai và lịch sử bất biến |
| Không rò tenant/CLB/trường nhạy cảm | ADM01–04 | API, export, cache, job, file và RLS tests |
| Thu/hoàn/giảm trừ đối soát | FIN, RPT02 | Nợ đợt cộng khớp nợ đơn, truy nguyên chứng từ |

Các chỉ số CRM phải có định nghĩa trước khi dùng đánh giá nhân viên:

- Số cơ hội: đếm lead riêng biệt sau lọc quyền; không đếm số dòng join activity.
- Won trong kỳ: sự kiện won có thời gian trong kỳ và nguồn hợp lệ; legacy không có thời điểm thật phải được tách nhóm chưa xác định, không gán thời điểm migration làm ngày bán.
- Tỷ lệ chuyển đổi: chọn rõ cohort cơ hội tạo trong kỳ hoặc cohort đóng trong kỳ; dashboard phải ghi basis, không trộn hai mẫu số.
- Việc quá hạn: activity mở có scheduled_at đã qua; không tính việc không có hạn hoặc đã hủy. Thời gian nằm ở stage lấy stage history; dữ liệu cũ thiếu lịch sử hiển thị chưa xác định.
- Thu tiền: receipt confirmed theo ngày xác nhận, hoàn tiền tách hoặc net theo nhãn chỉ số. Won count, doanh số đơn và cash collection là ba chỉ số khác nhau.
- Hội viên hoạt động: đếm member riêng biệt thỏa chính sách active đã chốt; gói active và lượt check-in là các chỉ số riêng.

Ưu tiên nghiệm thu trước là một hành trình đầy đủ: đăng nhập tenant → tiếp nhận khách → chăm sóc/hẹn → đơn/thu → cấp/duyệt gói → đặt lịch/check-in → đối soát. Tiếp theo nghiệm thu ngoại lệ hoàn/đổi gói, bàn giao/nghỉ việc và tính lương. Các business gate ở mục 10 vẫn là điều kiện khóa công thức và API tương ứng; khảo sát CRM nguồn mở không tự giải quyết chính sách CLB chưa chốt.

## 17. Kết quả kiểm tra bộ thiết kế và giới hạn

Kết quả ghi tại .design-tools/validation_results.json ngày 08/09/2026: **53 kiểm tra passed**, dùng @dbml/core để parse/export DBML và PostgreSQL chạy qua PGlite trong bộ nhớ biệt lập. DBML có **73 bảng, 278 khóa ngoại**; gồm 71 bảng dữ liệu tenant, tenants và permissions dùng chung.

Các nhóm đã chạy gồm parse DBML; migration baseline v1 có dữ liệu; giữ ID và suy ra context hợp lệ; đánh dấu snapshot lịch sử; so sánh schema fresh/upgrade; tenant RLS và liên kết ghép; owner/shift overlap; activity/appointment context; won có chứng từ và chống lặp; vòng đời request; view nợ/credit allocation; và migration giảm trừ cũ có staging. Chi tiết từng case và hạn chế nằm trong JSON kết quả, không suy ra rằng mọi hành vi Spring đã có kiểm thử.

Có thể tái chạy trong workspace với Node/Python và dependencies đã cài:

```text
python .design-tools/build_v2.py
node .design-tools/validate_v2.mjs
```

build_v2.py sinh lại DBML/SQL từ baseline và các quy tắc trong .design-tools; phải sửa nguồn sinh tương ứng nếu thay đổi artefact để lần build sau không ghi đè thay đổi thủ công.

**Chưa kiểm chứng:** PostgreSQL server nhiều connection, race giữa các loại lịch, lock/deadlock thực tế, HTTP authentication/RBAC/field masking, connection pool Spring, job/cache/file/export, frontend và hiệu năng dữ liệu lớn. Ma trận 67 function ở mục 9 và các use case trên là test specification cho giai đoạn lập trình, không phải 67 chức năng đã chạy.

Trước production cần chạy lại migration trên bản sao dữ liệu đã ẩn danh, đối soát staging credit, kiểm thử hai tenant qua API và chạy các case đồng thời bằng PostgreSQL thật. RLS bảo vệ phạm vi tenant; tài khoản DB backend vẫn là thành phần tin cậy và service phải thực thi quyền CLB/người sở hữu. Đợt này không thay đổi ứng dụng trong crm/vfl-web và không chạy migration dữ liệu thật.
