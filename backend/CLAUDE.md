# Backend CRM VFL — quy tắc bắt buộc khi thêm / sửa API

Java 21, Spring Boot, PostgreSQL (RLS theo `tenant_id`), Flyway. Package gốc `vn.vfl.crm`.
Quy ước nhóm (git, commit, PR, migration): `../CONTRIBUTING.md`. Cấu trúc thư mục: `SO_DO_CAU_TRUC_BACKEND_VLF_CRM.md`.
API phục vụ màn hình nên phải khớp chuẩn giao diện: `../frontend/docs/CHUAN_UI.md` (§4 form, §5 danh sách).

## API mới: theo "thế hệ 2"

- Đường dẫn tiếng Việt không dấu, khớp `frontend/src/features/<nhom>/api.ts` (vd. `/lead`, `/san-pham`, `/lop-nhom`). JSON trần, id dạng chuỗi.
- Tách **Command** (ghi) / **Query** (đọc) / luật thuần trong service; controller mỏng.
- Đổi API thì sửa `api.ts` của frontend **cùng PR**, Swagger phải đúng.

## Danh sách (khớp CHUAN_UI §5)

1. Endpoint trả danh sách có thể vượt ~50 dòng **phải phân trang**. Danh mục nhỏ cố định (CLB, khu, vai trò) thì không.
2. Tham số: `page` (đếm từ **1**, mặc định 1), `pageSize` (mặc định 20, kẹp trong 1..100 — màn chỉ cho 20/50/100), `search`, `sort`, cùng các bộ lọc theo tên mà frontend đưa lên URL.
3. Trả về đúng dạng `Paged<T>(List<T> items, int page, int pageSize, long total, int totalPages)` như các `*Views.Paged` đang có. Không chế dạng mới; màn cần `total` để hiện "41–60 / 1.234".
4. Phân trang **trong câu SQL** (`LIMIT/OFFSET` hoặc `Pageable`) và đếm `total` bằng câu đếm riêng. Không tải hết rồi cắt `subList` trong bộ nhớ (cách cũ của Sản phẩm / Voucher — đừng chép).
5. Dữ liệu tăng theo thời gian (phiếu thu, lượt check-in, hoàn tiền, nhật ký): bắt buộc phân trang + lọc khoảng ngày; sắp xếp mặc định mới nhất trước.
6. Đổi bộ lọc không làm lệch trang: kết quả phải ổn định theo `sort` + khoá phụ (`id`) để hai lần gọi cùng tham số ra cùng thứ tự.

## Lỗi (khớp CHUAN_UI §4 — lỗi hiện ngay dưới ô nhập)

1. Controller mới phục vụ frontend **phải** thêm vào `assignableTypes` của `exception/ProblemDetailsHandler`. Quên thì lỗi nghiệp vụ rơi thành 500.
2. Lỗi nghiệp vụ ném `ProblemException` (`badRequest`, `notFound`, hoặc `new ProblemException(status, title, errors)`).
3. Lỗi gắn được vào một ô: điền `errors` với **khoá = tên trường trong body request** (frontend gọi `loi.fieldError('tenTruong')`). Validation `@Valid` tự ra đúng dạng này.
4. `title` / thông điệp: tiếng Việt người dùng đọc được, nêu nguyên nhân + cách xử lý ("Khách đang có lead mở cùng nhu cầu tại CLB này."), không lộ tên bảng / stack trace.
5. Thêm unique index / check constraint mới: thêm tên constraint → câu thông báo vào `CONSTRAINT_MESSAGES` trong `ProblemDetailsHandler`.
6. Thao tác không hợp lệ theo trạng thái (huỷ phiếu đã đối soát, xoá bản đã phát hành…): 409 kèm lý do — màn hiện nguyên câu đó.

## Quyền

- Kiểm quyền trong service theo mã quyền (`LEAD_VIEW`, `MEMBER_VIEW`…), không chỉ dựa vào việc menu ẩn.
- Màn mới: ghi rõ mã quyền trong mô tả PR để frontend đặt đúng `permissionAny` cho mục menu. Quyền chỉ tính ở cấp tenant (`resourceBranchId = null`) thì frontend dùng `permissionTenantAny`.

## Dữ liệu và migration

- Tiền: số nguyên VNĐ, **chưa VAT** trừ khi tên trường ghi rõ. Thời điểm lưu UTC; frontend hiển thị giờ Việt Nam.
- Mọi bảng có `tenant_id`; truy vấn đi qua service để RLS có hiệu lực.
- Migration mới: `src/main/resources/db/migration/V<số>__<mo_ta>.sql`, số tăng dần. `ls` lại thư mục ngay trước khi chọn số (nhiều nhánh song song dễ trùng). **Không sửa** migration đã chạy ở bất kỳ môi trường nào.
- Thêm V mới thì thêm số đó vào danh sách trong `SchemaConformanceIT.migrationChainApplied` (test).
- Job `@Scheduled`, webhook hay việc chạy không có phiên đăng nhập: loại lớp đó khỏi pointcut của `config/TenantContextAspect` và tự đặt `crm.tenant_id` theo từng tenant. Test có principal sẽ không bắt được lỗi này — test cả trường hợp xoá SecurityContext.

## Trước khi báo xong

- `./mvnw -B -ntp verify` xanh (CI chạy đúng lệnh này).
- API danh sách mới: đã thử `page`, `pageSize` 20/50/100, `total` đúng khi có lọc.
- Lỗi nghiệp vụ trả 4xx dạng ProblemDetails (không phải 500), `errors` đúng tên trường.
