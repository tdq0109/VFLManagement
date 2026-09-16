# Thiết kế database CRM Phase 1

Thiết kế gồm **63 bảng, 163 khóa ngoại, 9 nhóm nghiệp vụ**, dùng PostgreSQL làm hệ quản trị tham chiếu. File `CRM_Phase_1.dbml` là sơ đồ đầy đủ để nhập vào dbdiagram.io. Các tên bảng/cột dùng tiếng Anh; ghi chú nghiệp vụ dùng tiếng Việt.

## 1. Cách xem sơ đồ

1. Mở `CRM_Phase_1.dbml` bằng VS Code, Notepad hoặc trình xem văn bản.
2. Sao chép toàn bộ nội dung.
3. Vào [dbdiagram.io/d](https://dbdiagram.io/d), thay nội dung mẫu trong khung DBML bên trái bằng nội dung đã sao chép.
4. Sơ đồ bên phải được sinh từ các bảng và khóa ngoại. Phóng to, tìm tên bảng hoặc xem từng nhóm để đọc chi tiết. Có thể lưu vào tài khoản dbdiagram của bạn.

DBML dùng `TableGroup`, ghi chú, khóa chính, khóa ngoại, unique, index và check constraint. Cú pháp quan hệ tùy chọn dùng `>?` và `-?`, tương ứng quan hệ nhiều-một hoặc một-một có khóa ngoại nullable. Tham khảo [tài liệu DBML](https://dbml.dbdiagram.io/docs/) và [nhóm bảng, ghi chú và màu sắc](https://dbml.dbdiagram.io/syntax/enrichment-visualization/).

File `CRM_Phase_1_bo_sung_PostgreSQL.sql` chứa index/ràng buộc bổ sung và các view báo cáo tham khảo. File này chạy **sau** khi tạo bảng từ DBML; đây không phải toàn bộ migration ứng dụng. Những quy tắc liên bảng ở mục 7 vẫn cần code transaction hoặc trigger.

## 2. Phạm vi và giả định

Thiết kế phục vụ một doanh nghiệp có một hoặc nhiều CLB. Hội viên có thể mua nhiều gói đồng thời, ví dụ Gym và PT. Hỗ trợ gói gia đình qua danh sách người sử dụng, nhưng số người và cách chia buổi phải được cấu hình theo từng gói; không tự suy diễn từ mã FML2/FML3 trong Excel.

Phase 1 bao gồm hồ sơ hội viên, quyền sử dụng gói, ra/vào CLB, hồ sơ nhân sự và vai trò, phân ca/chấm công/lương, lịch lớp và PT, đặt lịch/điểm danh, bán quầy, hợp đồng, trả góp/đặt cọc/hoàn tiền và dashboard. Khách tham quan, trial, nguồn khách, phân chia doanh số và chỉ tiêu được bổ sung vì có trong các sheet Excel.

Các mục kho, thiết bị, mua hàng, chiến dịch marketing, voucher nhiều điều kiện và kế toán sổ cái đầy đủ chỉ xuất hiện như định hướng ở sheet `Quy trình ERP`, chưa phải yêu cầu triển khai Phase 1. Bản này có bán hàng lẻ nhưng chưa quản lý nhập/xuất/tồn kho. Chưa có mô hình SaaS nhiều doanh nghiệp độc lập, cổng thanh toán cụ thể, hóa đơn điện tử hay chữ ký số. `receipt_no` là số biên nhận nội bộ, không thay số hóa đơn điện tử.

Tiền dùng `numeric`, không dùng float. Tỷ lệ lưu từ 0 đến 1. Mốc giao dịch dùng `timestamptz`; ngày sinh, kỳ lương dùng `date`. Thời gian báo cáo quy đổi theo `branches.timezone`. Không lưu tuổi, ngày/tháng/năm tách rời, MTD hoặc số buổi còn lại thành dữ liệu gốc trùng lặp.

## 3. Cấu trúc tổng quan

| Nhóm | Số bảng | Vai trò |
|---|---:|---|
| Nền tảng | 12 | CLB, phòng/khu, loại dịch vụ, nhân sự, vai trò, tài khoản, phân quyền, audit |
| Khách hàng | 7 | Hồ sơ khách, hồ sơ hội viên, nguồn khách, lead, chăm sóc và tham quan |
| Danh mục gói | 4 | Sản phẩm, phiên bản giá/chính sách, quyền dịch vụ và CLB áp dụng |
| Bán hàng | 11 | Đơn hàng, hợp đồng, lịch phải thu, thanh toán, hoàn/giảm trừ, chia doanh số |
| Hội viên | 8 | Gói đã mua, người dùng gói, quyền sử dụng, bảo lưu, thay đổi gói, sổ lượt |
| Booking | 6 | Mẫu lịch lặp, buổi thực tế, giáo viên, đặt chỗ, trial, lịch sử trạng thái |
| Ra/vào | 3 | Thẻ/QR, lượt vào/ra hợp lệ và lần kiểm tra bị từ chối |
| Chấm công và lương | 11 | Mẫu ca, phân ca, giờ công, nghỉ phép, điều kiện lương, thu nhập và chi lương |
| Dashboard | 1 | Mục tiêu/commit; số thực hiện lấy từ các bảng giao dịch |

```mermaid
erDiagram
    customers ||--o| members : ho_so_hoi_vien
    customers ||--o{ orders : mua
    orders ||--|{ order_items : chi_tiet
    orders ||--o| contracts : hop_dong
    orders ||--o{ payments : thu_hoan
    products ||--|{ product_versions : phien_ban
    product_versions ||--o{ order_items : ban
    order_items ||--o{ memberships : cap_goi
    memberships ||--|{ membership_participants : nguoi_dung
    memberships ||--|{ membership_entitlements : quyen
    membership_entitlements ||--o{ usage_ledger : cong_tru_luot
    sessions ||--o{ bookings : dat_cho
    customers ||--o{ bookings : tham_gia
    membership_entitlements o|--o{ bookings : thanh_toan_bang_goi
    employees ||--o{ session_staff : day
    sessions ||--o{ session_staff : giang_vien
    employees ||--o{ employee_attendance : cham_cong
    employees ||--o{ payroll_slips : bang_luong
```

Sơ đồ trên là phần lõi để định hướng đọc. Cardinality tối thiểu như đơn đã xác nhận phải có ít nhất một dòng được kiểm soát khi chốt giao dịch; bản nháp có thể chưa có dòng. Sơ đồ DBML chứa đủ các bảng phụ và liên kết chi tiết.

### Các quyết định ảnh hưởng trực tiếp đến chức năng

**Khách hàng và hội viên:** `customers` lưu một người xuyên suốt vòng đời. `members` là hồ sơ hội viên mở rộng 1–1, không phải từng lần mua gói. Một người mua hai gói vẫn chỉ có một customer và một member. Không unique điện thoại vì gia đình có thể dùng chung số. CCCD được mã hóa và dùng HMAC chuẩn hóa để tìm trùng; không dùng hash không khóa cho định danh dễ đoán.

**Gói mẫu và gói đã mua:** `products` định danh sản phẩm; `product_versions` lưu giá/chính sách theo phiên bản. `memberships` là từng gói thực tế đã cấp. Phiên bản đã bán giữ nguyên, giúp tăng giá tháng sau không làm đổi hợp đồng cũ. Thời hạn và chính sách quan trọng được chụp lại khi cấp gói. Hàng retail không tạo memberships.

**Hợp đồng, tiền và sử dụng:** `contracts` lưu văn bản/trạng thái ký; `payments` lưu từng lần thu/hoàn; `memberships` lưu trạng thái sử dụng. Một hợp đồng đã ký có thể mới đặt cọc và gói chưa kích hoạt. Hệ thống không gộp ba trạng thái thành một cột.

**Gia đình và vé vô danh:** mỗi người trong gói có một `membership_participants`. Quyền chung có `membership_entitlements.participant_id=NULL`; quyền riêng gắn đúng participant. Vé ngày/bơi vô danh có participant `is_bearer=true`, không cần tạo hội viên giả. Mỗi vé có token riêng. Muốn đặt lớp/PT phải có hồ sơ khách xác định.

**PT và ra/vào:** `access_visits` ghi đến/rời CLB; `bookings` ghi tham gia buổi PT/lớp. Quyền `access` và `pt`/`class` độc lập. Quét cửa không tự động mất một buổi PT. Gói PT có cho vào cửa hay cần kèm gói Gym là cấu hình `plan_benefits`, không hard-code.

**Sale/PT:** `sales_attributions` lưu N người chia doanh số, không giới hạn hai Sale/hai PT. `membership_staff_assignments` lưu người chăm sóc/dạy, có lịch sử hiệu lực. `session_staff` là người thực sự dạy buổi đó. Ba loại phân công này khác nhau.

**Lương:** `compensation_terms` lưu lịch sử điều kiện tính lương. `staff_earnings` ghi khoản hoa hồng/tiền dạy đã phát sinh. `payroll_lines` chụp lại công thức, công và số tiền khi chốt lương; sửa thỏa thuận lương sau đó không làm thay đổi bảng lương cũ.

## 4. Ánh xạ workbook sang database

Nguồn đã đọc: 10 sheet của `WB nháp.xlsx`. Các đoạn mô tả/quy trình trong workbook được dùng như tài liệu nghiệp vụ, không được xem là lệnh thao tác hay tự động mở rộng phạm vi người dùng yêu cầu.

| Sheet và vị trí | Database/logic tương ứng |
|---|---|
| `DOANH SỐ!F2:K2`, `AT2:AU2` | `customers` cùng `lead_sources`, `source_details`; nguồn từng cơ hội qua `leads` |
| `DOANH SỐ!L2:R2` | `payments.receipt_no`, `contracts.contract_no/contract_type`, `products`, `product_versions`, phương thức thanh toán; trạng thái thu tiền tính từ số phải thu và số đã thu |
| `DOANH SỐ!S2:Y2` | Giá/ưu đãi/thuế snapshot ở `order_items`; tiền thu và phí POS ở `payments` + `payment_allocations` |
| `DOANH SỐ!Z2:AH2` | `orders.created_by`/`payments.received_by`, `sales_attributions`, `sales_credit_events` |
| `DOANH SỐ!AI2:AU2` | Buổi/tháng gốc ở version; cộng buổi/ngày/tháng ở dòng bán và sổ lượt; quà tặng; thời hạn/trạng thái gói và các lần bảo lưu |
| `DANH SÁCH HỘI VIÊN!B3:AH3` | View ghép `customers`, `members`, `memberships`, `membership_participants`, đơn/hợp đồng, phân công Sale/PT, bảo lưu. Sheet này chứa thông tin cả khách và gói nên không chuyển nguyên sheet thành một bảng |
| `CHECK SHOW PT!E2:T2` | `sessions`, `bookings`, `session_staff`, `usage_ledger`, gói và hợp đồng liên quan; giá một buổi là chỉ số dẫn xuất có basis rõ |
| `SHOW TRIAL!E2:M2` | `bookings.is_trial`, `trial_code`, `trial_outcome_id`, `sessions`, `session_staff`, nguồn từ lead/customer, người nhập và ghi chú |
| `BÁO CÁO KHÁCH THAM QUAN!E2:O2` | `club_visits`, `customers`, nguồn, CS/Sale/PT tiếp khách, outcome |
| `CHECK SHOW LỚP NHÓM!E2:M2` | `sessions`, `session_staff`, sĩ số thực tế từ bookings đã check-in; hệ số pay từ `session_staff.pay_factor` |
| `TOTAL PT!B2:R2`, `S2:AF2` | Gói/hợp đồng/PT phụ trách; tổng lượt từ sổ lượt; T1–T12 là kết quả group theo năm/tháng, không tạo 12 cột trong database |
| `META DATA!J4:S62` | Nguồn khách, sản phẩm/giá, loại hợp đồng, phương thức thanh toán. Phải phân biệt các khối bảng khác nhau trong cùng sheet |
| `META DATA!J70:L75`, `N102:N107`, `K122:L126` | Phân loại trial, mã trial, F.O/F.A, trạng thái tham quan, kết quả lớp, hệ số pay |
| `WB!B4:L33`, `B37:AH62`, `B66:N70` | `kpi_targets` và view: target, MTD, balance, new/renew, tiền thu theo phương thức, visit, trial, PT show, ngày/tuần/tháng |
| `Quy trình ERP!A1:I77` | Tham chiếu các luồng lead→member, kích hoạt, bảo lưu, check-in, PT, booking, payment và renewal; những câu hỏi trong sheet vẫn cần chủ nghiệp vụ quyết định |
| Yêu cầu nhân sự của người dùng | Bổ sung hồ sơ, vai trò, ca, chấm công và lương vì workbook chưa có bảng nhân sự/lương đầy đủ |

STT, ĐẾM, ngày/tháng/năm phụ trợ, tổng show, MTD, số buổi còn lại và số lần bảo lưu là dữ liệu dẫn xuất. Số hóa nguyên các cột công thức này sẽ làm database trùng thông tin và khó đối soát.

Khi nhập dữ liệu cũ, không ghép người bằng tên đơn thuần; dùng mã khách/mã hội viên, sau đó đối soát số điện thoại và định danh. Các dòng mẫu/công thức trống, số thứ tự cột và danh mục dropdown không phải giao dịch. Nếu chỉ có số đã tập theo tháng mà thiếu từng ngày, ghi adjustment số dư tại ngày chuyển đổi với lý do rõ, không tạo lịch sử buổi tập giả. Trường hợp thiếu thời gian kết thúc buổi, không tự suy đoán như dữ liệu thực tế.

## 5. Luồng nghiệp vụ

### Bán gói, hợp đồng, đặt cọc và kích hoạt

1. Tìm/tạo customer; gắn lead và nhân viên bán nếu có.
2. Tạo đơn draft, chọn phiên bản gói, ghi giá/chiết khấu/thuế/quà tặng snapshot. Chiết khấu phần trăm áp trước, tiền giảm trực tiếp áp sau, theo công thức workbook.
3. Đơn contract có một hợp đồng; đơn POS có thể không có hợp đồng. `previous_contract_id` liên kết renew/upgrade/extension với hợp đồng trước.
4. Chốt đơn và hợp đồng; tạo lịch phải thu nếu chia đợt. Một receipt có thể phân cho nhiều đợt qua `installment_allocations`, đồng thời phân cho các dòng hàng qua `payment_allocations`.
5. Chỉ giao dịch `payments.status='confirmed'` mới tính là tiền đã thu. Sự kiện nhận webhook/lệnh retry dùng cùng `idempotency_key`.
6. Cấp memberships theo số lượng; sao chép quyền và CLB sử dụng. Mỗi quyền giới hạn được ghi một grant ban đầu và bonus riêng, không cộng số dư lần nữa từ `initial_units_snapshot`.
7. Chỉ kích hoạt khi đạt tỷ lệ trả tối thiểu của dòng gói và hợp đồng đáp ứng điều kiện ký. Giá trị gói bằng 0 thì xử lý điều kiện thanh toán là đã đủ, không chia cho 0. MBS/PT tạo hồ sơ member cho người sử dụng xác định nếu chưa có.

Giá, thuế và chiết khấu được chốt theo dòng, không sửa sau xác nhận. Điều chỉnh dùng chứng từ giảm trừ/giao dịch mới và audit. Các cột `*_snapshot` không được tính lại từ danh mục hiện tại.

### Check-in/check-out

Đọc token → xác định participant → kiểm tra token còn hiệu lực, người dùng/gói chưa bị khóa, thời hạn `[valid_from, valid_until)`, bảo lưu được duyệt đang hiệu lực, quyền CLB, dịch vụ/khung giờ/ngày, giới hạn lượt và điều kiện công nợ → ghi lượt vào → trừ quyền access nếu có định lượng. Toàn bộ kiểm tra/cập nhật phải cùng transaction.

Không chỉ tin `memberships.status`: job chuyển expired/frozen có thể chạy trễ, nên luôn kiểm tra timestamp và bảng freeze tại thời điểm vào cửa. Gói pending có thể chưa có ngày; khi active phải có `valid_from` và `valid_until`. Trạng thái exhausted chỉ áp khi các quyền cần định lượng đều hết và không còn quyền không giới hạn đang dùng được.

Check-out cập nhật đúng lượt đang mở, không trừ lượt lần nữa. Chặn hai lượt đang mở cho cùng khách trong cùng CLB kể cả quét hai gói khác nhau. Vé vô danh kiểm soát theo participant. Lần bị từ chối ghi `access_attempts`, không tính vào lượt tập. Tự đóng lượt quên checkout phải gắn `checkout_source='auto'` và có chính sách giờ cụ thể.

### Đặt lịch và chấm show

`class_series` sinh các `sessions` thực tế bằng thời gian địa phương/zone. Dời một buổi không thay `series_occurrence_at`, nên bộ sinh lịch không tạo lại buổi cũ. Mọi lịch PT/lớp đều có starts_at/ends_at, sức chứa và giáo viên.

Khi đặt: kiểm tra khách, quyền đúng loại dịch vụ, gói còn hiệu lực **tại buổi học**, CLB được phép, lịch rảnh giáo viên/phòng/khách, ca làm việc và nghỉ phép, sĩ số, số lượt khả dụng. Giữ lượt bằng `reserved_units`, chưa trừ sổ lượt. Pending phải có TTL và được giải phóng khi hết hạn. Waitlist không giữ chỗ/lượt.

Luồng chính: pending → confirmed → checked_in → completed. Nhánh khác: waitlisted → confirmed; pending/confirmed → cancelled; confirmed → no_show. Chỉ người có quyền được xác nhận hoàn thành, hủy muộn hoặc override.

Hoàn tất/chấm no-show có phạt: ghi consume một lần cho `(booking_id, consumption_cycle)`, giải phóng reservation và chuyển trạng thái trong cùng transaction. Hủy đúng hạn giải phóng reservation, không trừ lượt. Hủy muộn/no-show dùng chính sách snapshot của gói. Đổi lịch phải kiểm tra lại tất cả điều kiện; không chỉ update giờ.

Sửa show sai: thêm reversal đúng bằng số đối của consume cũ, cùng entitlement; ghi booking_event/audit. Nếu thực sự mở lại để học lần nữa, tăng `consumption_cycle`, giữ lượt lại và cho phép consume của chu kỳ mới. Không xóa consume cũ. Gói không giới hạn có thể ghi consume để thống kê, nhưng không áp điều kiện số dư >= 0 và không ghi grant vô hạn.

Lớp có nhiều giáo viên dùng `session_staff`. Sĩ số thực tế tính từ booking có `checked_in_at`, loại các booking đã hủy; không đồng nhất sức chứa với số người thực học. Tiền dạy = phí snapshot × hệ số pay được duyệt; hỗ trợ lớp hủy vẫn có tiền dạy theo quyết định doanh nghiệp.

### Bảo lưu, gia hạn, chuyển nhượng

Mỗi lần bảo lưu có thời điểm bắt đầu/kết thúc, lý do và người duyệt. Không cho khoảng bảo lưu đã duyệt chồng nhau; tính hạn mức theo các lần được duyệt. Nếu cộng bù hạn, tạo đúng một membership_change gắn freeze, rồi cập nhật `valid_until`. Không vừa cộng theo freeze khi query vừa cộng vào gói.

Renew tạo đơn/hợp đồng/gói mới và liên kết gói trước. Extension trả phí có dòng bán mới nhưng dùng `membership_changes.related_order_item_id` để cộng hạn vào gói hiện tại, **không đồng thời cấp thêm gói mới** cho cùng dòng extension. Upgrade hủy/đóng phần quyền gói cũ theo chính sách và cấp gói mới có liên kết. Chuyển nhượng đóng hiệu lực participant cũ, thu hồi token, xử lý booking tương lai, thêm participant mới; sổ lượt vẫn nằm ở gói/quỹ đúng phạm vi. Không thay customer_id trên lịch sử cũ.

### Chấm công và lương

Phân ca → thu nhận phiên vào/ra → ghi khoảng nghỉ → duyệt công/điều chỉnh → đối chiếu nghỉ phép → tính lương theo điều kiện có hiệu lực trong từng phần kỳ → cộng tiền dạy/hoa hồng đã duyệt → ghi payroll_lines → duyệt phiếu → chi trả nhiều lần nếu cần.

Giờ công trả lương lấy phần giao của phiên công đã duyệt với kỳ tính, trừ khoảng nghỉ không lương; không lấy giờ hiện tại cho phiên chưa checkout. Ca qua đêm được cắt đúng ranh giới kỳ. Nếu đổi lương giữa kỳ, chia thành các dòng theo từng compensation_term. Bảng lương đã duyệt không sửa trực tiếp; điều chỉnh ở kỳ tiếp theo hoặc theo quy trình hủy có audit. Không dùng mức lương hiện tại để tính lại kỳ đã đóng.

## 6. Tiền, doanh số và dashboard

Trong `DOANH SỐ`, công thức thực tế là:

```text
V4 = S4 × (1 − U4) − T4           -- sau ưu đãi, gồm VAT
X4 = V4 − V4 / 1.08              -- VAT workbook
Y4 = (V4 − W4) / 1.08            -- “THỰC THU” workbook
```

Vì Y4 trừ phí POS trước khi chia 1.08, đây là **cách tính KPI hiện hữu của workbook**, không tự xem là định nghĩa doanh thu kế toán hay tiền vào ngân hàng. Hệ thống lưu riêng tổng tiền, tiền chưa thuế, thuế và phí. Thuế suất là dữ liệu cấu hình và snapshot theo dòng; không mặc định mọi giao dịch đều chịu 8%.

| Chỉ số | Công thức/nguồn |
|---|---|
| Giá trị đơn sau giảm trừ | Tổng order_items.gross_amount − credit_note_items.gross_amount đã issued |
| Thu ròng của khách | Tổng receipt.amount confirmed − tổng refund.amount confirmed |
| Tiền còn phải thu | Giá trị đơn sau giảm trừ − thu ròng; nếu âm là số còn phải hoàn/tiền khách dư, không ép về 0 khi đối soát |
| Dòng tiền sau phí | Thu ròng − tổng pos_fee của giao dịch confirmed; phí dương là chi phí, phí âm là được hoàn phí |
| Tiền thu chưa thuế | Tổng net_amount phân bổ, lấy dấu theo receipt/refund |
| KPI tương thích WB | Với mỗi allocation: `(signed_gross − allocated_pos_fee)/(1+tax_rate)`; làm tròn theo chính sách. Phí dùng dấu kinh tế, không nhân dấu refund thêm lần nữa |
| Doanh số Sale/PT | Tổng sales_credit_events.credited_amount theo một basis đã chọn và theo credit_group |
| Hoa hồng phải trả | staff_earnings loại commission đã approved; không bằng trực tiếp doanh số được chia |
| Số hợp đồng new/renew | COUNT DISTINCT contracts.id theo loại, ngày ký, trạng thái hợp lệ; không đếm số lần trả tiền |
| MTD | Tổng số thực hiện từ đầu tháng đến mốc báo cáo, cùng năm và timezone CLB |
| % đạt | Actual / Target; target=0 trả NULL/chưa đặt chỉ tiêu |
| Balance mục tiêu | Target − Actual; đây không phải công nợ |
| Hội viên đang hoạt động | COUNT DISTINCT customer_id thuộc members, có ít nhất một gói hợp lệ, loại bearer, loại freeze hiện tại |
| Gói sắp hết hạn | memberships trong khoảng hạn chọn, có người dùng còn hiệu lực |
| Lượt CLB | COUNT access_visits theo checked_in_at; không cộng club_visits |
| Khách tham quan | COUNT club_visits, có thể nhóm theo nguồn |
| Trial | bookings.is_trial, ngày sessions; phân biệt đặt, đã đến, no-show và outcome F.O/F.A |
| PT sessions | Số booking PT hoàn tất/thực học; no-show bị phạt là lượt đã trừ nhưng không phải show thực học |
| Số lượt còn lại | SUM usage_ledger.delta_units; NULL cho không giới hạn |
| Số lượt có thể đặt | Số dư − SUM reserved_units của pending/confirmed/checked_in còn hiệu lực |
| Chi phí dạy | staff_earnings loại teaching; có thể nhóm theo session/giáo viên/kỳ |
| Lương phải trả/còn phải trả | Tổng payroll_lines / trừ payroll_payments confirmed có dấu |

Mỗi nhóm chia doanh số SALE/PT có tổng tỷ lệ 100% riêng. Ví dụ một giao dịch 10 triệu có thể được ghi 10 triệu cho nhóm Sale và 10 triệu cho nhóm PT theo chính sách; **tổng CLB vẫn 10 triệu**, không lấy tổng hai nhóm. Không SUM header payment sau khi JOIN nhiều allocation/attribution/participant. Các view trong file SQL tổng hợp từng nguồn trước khi JOIN để tránh nhân bản tiền và lượt.

Dashboard doanh số theo ngày thu và dashboard giá trị hợp đồng theo ngày ký là hai báo cáo khác nhau. Khi nhập số lịch sử WB theo ngày bán, cần giữ cùng basis/thời điểm để đối soát; không đổi sang cash basis mà kỳ vọng hai số luôn khớp.

Các view được cung cấp: `v_order_balance`, `v_installment_balance`, `v_entitlement_balance`, `v_daily_collections`, `v_employee_sales`, `v_class_occupancy`, `v_pt_monthly_show`, `v_payroll_balance`. Có thể thêm materialized view khi dữ liệu lớn; chúng là dữ liệu tính lại được, không phải nguồn nghiệp vụ chính.

## 7. Ràng buộc bắt buộc khi triển khai

Khóa ngoại chỉ xác nhận bản ghi tồn tại; chúng không tự bảo đảm hai đường liên kết cùng trỏ đến đúng hợp đồng, CLB hoặc người. Các kiểm tra dưới đây cần trigger/transaction, ngoài PK/FK/CHECK đã có trong DBML.

| Nhóm | Quy tắc phải thực thi |
|---|---|
| Nguồn khách | source_detail phải thuộc source_id nếu cùng được nhập; nếu chưa xác định nguồn cha thì để detail NULL và ghi chú chờ đối soát |
| Đơn/hợp đồng | Đơn confirmed phải có >=1 dòng, sold_at, số tiền hợp lệ; contract channel phải có khách, hợp đồng ký cần người/thời điểm ký; previous links không có chu trình |
| Thuế/giá | Tính net/tax đúng tỷ lệ snapshot, phân bổ sai số làm tròn vào dòng cuối; không giảm quá giá; tổng credit cùng dòng không vượt giá trị bán |
| Thanh toán | Allocation và installment phải cùng order với payment; tổng gross allocation = amount, tổng fee allocation = pos_fee; lịch trả được dùng thì tổng installment allocation = amount; chỉ confirmed mới ghi KPI |
| Trả/hoàn | Refund tham chiếu receipt confirmed cùng order; tổng refund không vượt receipt gốc và phần đã phân bổ theo dòng; credit note thuộc cùng order; hoàn tiền và giảm nghĩa vụ phải thu là hai bước khác nhau |
| Nợ/kích hoạt | Chính sách ratio theo phần tiền đã phân cho dòng gói. Công nợ quá hạn lấy lịch due trừ phân bổ thu/hoàn, không chỉ lấy tổng số dư đơn; ngưỡng chặn cần cấu hình |
| Cấp gói | product_version của gói suy qua order_item, chỉ cấp sản phẩm dịch vụ; instance_no từ 1..quantity. Dòng extension không được đồng thời cấp instance mới. Chỉ một grant ban đầu cho mỗi quỹ giới hạn |
| Người dùng gói | Participant/quỹ/booking/access/token phải thuộc cùng membership. Customer của booking/access phải đúng participant; quỹ cá nhân chỉ người đó dùng, quỹ chung cho participant còn hiệu lực |
| Nhóm người | Không chồng thời gian participant của cùng người trong một gói; số participant đồng thời <= max_participants_snapshot; bearer chỉ cho vé cho phép vô danh |
| Dịch vụ/CLB | Entitlement đúng service_type và usage_kind của cửa/buổi học; phòng/session/series thuộc đúng branch; giáo viên phải có vai trò, phân công và ca phù hợp ở branch |
| Bảo lưu/hạn | Freeze được duyệt không chồng nhau, trong hạn gói, không vượt số lần/ngày được phép; thời hạn dùng khoảng nửa mở; kiểm tra lại booking tương lai sau bảo lưu/đổi hạn |
| Đặt chỗ | Khóa row session và entitlement trước khi kiểm tra, giữ/chuyển/trừ lượt; COUNT số chỗ chiếm không vượt capacity; waitlist không chiếm chỗ; pending hết hạn được giải phóng bằng job có audit |
| Trùng lịch | Lịch giáo viên, khách và phòng độc quyền không giao nhau; kiểm tra cả khi tạo/đổi session, đổi giáo viên, đổi phòng, đổi booking, ca hoặc nghỉ phép. Không coi unique giờ bắt đầu là chống giao nhau |
| Sổ lượt | consume gắn đúng nguồn và chu kỳ; reversal cùng quỹ, đúng số đối, chỉ đảo một lần, không đảo reversal; quỹ giới hạn không âm sau xét reservations; thao tác lại với cùng idempotency key trả kết quả cũ |
| Chia doanh số | Tổng share_ratio =1 theo dòng + nhóm; attribution và allocation cùng order_item; tổng credited theo nhóm = basis tương ứng sau làm tròn; refund dùng tỷ lệ của phần thu gốc |
| Nhân sự/lương | Vai trò, thỏa thuận lương, ca và công kiểm tra khoảng hiệu lực; attendance phải đúng nhân viên/CLB của ca; break trong attendance, không chồng nhau; lương lấy công đã duyệt |
| Thu nhập/chi lương | Nguồn earning phải đúng employee; earnings approved mới đưa vào đúng phiếu; không trả trùng source; earning/chi lương đảo đúng người/phiếu và số đối; tổng chi không vượt thực lĩnh trừ trường hợp tạm ứng được phê duyệt |
| Phân quyền | Kiểm tra quyền và chi nhánh ở server cho mọi đọc/ghi; HR/Finance kiểm soát dữ liệu lương/định danh; FK user_branch_roles không tự thực hiện RBAC |
| Lưu lịch sử | Không hard-delete đơn, thanh toán, sổ lượt, công/lương đã chốt. FK mặc định NO ACTION; lưu inactive/archived cho danh mục; dùng audit, reversal hoặc chứng từ điều chỉnh |

Để chống race condition, mọi luồng ghi phải tuân thủ cùng thứ tự khóa: các row bảo vệ lịch (employee/customer/space theo thứ tự id tăng), session, membership, entitlement, booking; luồng tiền khóa order rồi payment/dòng phân bổ. Chỉ khóa row dữ liệu con sau khi kiểm tra mà không có khóa bảo vệ chung sẽ vẫn có thể đặt trùng. Nếu dùng SERIALIZABLE hoặc optimistic version, cần retry có giới hạn và cùng idempotency key.

PostgreSQL không hỗ trợ CHECK tham chiếu tùy ý sang dòng/bảng khác để bảo đảm các tổng trên; dùng FK/unique/exclusion hoặc trigger/transaction phù hợp. Tham khảo [constraints](https://www.postgresql.org/docs/current/ddl-constraints.html), [partial indexes](https://www.postgresql.org/docs/current/indexes-partial.html), [row locking](https://www.postgresql.org/docs/current/explicit-locking.html).

## 8. Ví dụ kiểm thử nghiệp vụ cho đội phát triển

| Tình huống | Kết quả mong đợi |
|---|---|
| Gói PT 12 buổi, tặng 2, đã học 3, giữ 2 | Grant 12 + bonus 2 − consume 3 = dư 11; còn có thể đặt 9 |
| Hai lễ tân đặt cùng lượt cuối đồng thời | Chỉ một giao dịch giữ lượt thành công; giao dịch còn lại thấy số dư khả dụng mới |
| Retry xác nhận hoàn tất một booking | Chỉ có một consume trong chu kỳ hiện tại |
| Đảo show sai rồi học lại | Consume −1, reversal +1, tăng cycle, consume mới −1; số dư giảm tổng cộng 1 |
| Khách quét thẻ Gym và thẻ bơi khi chưa checkout cùng CLB | Không tạo hai lượt đang mở cho cùng customer |
| Gói gia đình 3 người | Mỗi người có participant; chỉ giữ một quỹ shared hoặc ba quỹ per_person đúng cấu hình, không nhân đôi số lượt |
| Hợp đồng 10 triệu, đã thu 4 triệu | Còn phải thu 6 triệu; trạng thái thu tiền là partial/đặt cọc theo lịch, không đếm thành hợp đồng thứ hai |
| Đơn 10 triệu, thu 4 triệu, credit 2 triệu, refund 1 triệu | Nghĩa vụ 8 triệu, thu ròng 3 triệu, còn phải thu 5 triệu |
| Thu một lần 5 triệu cho hai đợt | Một payment, hai installment_allocations; số tiền tổng vẫn 5 triệu |
| Một dòng đơn chia Sale và PT | Dashboard CLB lấy dòng tiền một lần; báo cáo cá nhân phân nhóm rõ |
| Buổi PT no-show bị trừ lượt | Giảm số dư; không tăng chỉ số show thực học |
| Ca 22:00–06:00 qua ngày/kỳ | Tính đúng timestamp, cắt kỳ; không ra số giờ âm |
| Lương tăng giữa tháng | Các dòng base tương ứng từng thời đoạn; kỳ đã chốt không bị tính lại khi đổi danh mục |
| Đổi lịch vào thời gian PT đã dạy lớp khác | Bị từ chối hoặc yêu cầu người có quyền thay giáo viên/đổi giờ |

Đây là các tiêu chí nghiệm thu cho phần triển khai, không phải tuyên bố đã có ứng dụng chạy các giao dịch này. File DBML được kiểm tra cấu trúc và nạp trên dbdiagram; chưa triển khai database production hay tích hợp máy chấm công/cổng thanh toán.

## 9. Các quyết định nghiệp vụ còn cần chốt

1. F.O/F.A có nghĩa gì và trạng thái nào tính là trial thành công. Hiện giữ nguyên mã, không tự gán conversion.
2. `RENEW` và `GIA HẠN`: thiết kế tạm tách mua chu kỳ/gói mới (`renew`) và cộng hạn vào gói hiện tại (`extension`). Nếu quy trình thực tế khác, đổi chính sách trước khi nhập dữ liệu.
3. Ngưỡng đặt cọc được kích hoạt, số ngày công nợ quá hạn bị chặn, quyền phê duyệt ngoại lệ. Mặc định kỹ thuật tỷ lệ kích hoạt là 100%; điều chỉnh theo gói khi cấu hình.
4. Hạn hủy, phạt no-show/hủy muộn, số lần/ngày bảo lưu, cách cộng tháng ở ngày cuối tháng và quyền chuyển nhượng. Mặc định kỹ thuật không tự phạt lượt; cần cấu hình trước vận hành.
5. Gói gia đình/PT nhóm dùng chung hay riêng quỹ buổi; gói PT có kèm quyền ra/vào hay không; vé ngày là một lần vào hay ra/vào nhiều lần trong ngày.
6. Chọn basis dashboard/commission: thu thực, chưa VAT, hay công thức WB. Thống nhất xử lý phí POS/hoàn phí và thời điểm ghi nhận trước khi đối soát báo cáo.
7. Lương theo tháng/giờ/ngày, chuẩn công, hệ số overtime, tiền dạy, bậc hoa hồng, thưởng/phạt và khoản khấu trừ. Thiết kế lưu được lịch sử và kết quả, nhưng workbook chưa cung cấp đủ chính sách để viết công thức tính lương tự động.

Các điểm này là tham số/quy tắc còn thiếu, không làm mất cấu trúc quan hệ của sơ đồ. Khi chốt, đội phát triển cập nhật chính sách và bổ sung trigger/service theo mục 7.
