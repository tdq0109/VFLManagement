# Rà soát đối chiếu: hiện trạng so với *Thiết kế hệ thống tạo hợp đồng và hội viên v1.0*

**Ngày rà soát:** 24/09/2026
**Tài liệu đích:** `Thiet-ke-he-thong-tao-hop-dong-va-hoi-vien.docx` (v1.0, 24/09/2026)
**Mốc mã nguồn:** BE `6895d18`, FE `325a101`
**Phương pháp:** đọc toàn bộ 790 đoạn của tài liệu, đối chiếu từng mục với mã nguồn và schema
thật. Mỗi kết luận dưới đây đều có căn cứ ở file/dòng, không suy đoán.

---

## 0. Tóm tắt điều hành

Luồng **đường chuẩn** (happy path) đã chạy đúng thiết kế đầu-cuối: một nút *Xác nhận đã thanh
toán* đưa hợp đồng từ thu tiền tới `completed` và gói tới `active`. Đã kiểm trên DB thật
(HD-00024 → MEM-000007 active, đủ ngày hiệu lực).

Phần còn thiếu tập trung ở **bốn nhóm**, xếp theo mức chặn:

| # | Nhóm | Mức | Vì sao quan trọng |
|---|---|---|---|
| 1 | **Endpoint thủ công vẫn mở** | 🔴 Chặn nghiệm thu | §13.3 và tiêu chí §20 dòng 1. UI đã gỡ, API thì chưa — ẩn nút không phải cơ chế bảo vệ |
| 2 | **Không có product readiness gate** | 🔴 Chặn nghiệm thu | D07 và §11.1. Đang bán được sản phẩm thiếu quyền lợi; 6 gói hiện tại 0 entitlement |
| 3 | **Không có trạng thái `scheduled` / future start** | 🟠 Thiếu tính năng | §5.2, §6.2, §8.3. DB chưa cho phép giá trị này |
| 4 | **Không có quan sát và đối soát** | 🟠 Vận hành mù | §17. Không phát hiện được `completed` mà gói pending |

Ngoài ra có một nhóm **lệch từ vựng** (mã quyền, tên trường response, nhãn UI) không chặn chức
năng nhưng làm tài liệu và mã nói hai thứ tiếng khác nhau.

---

## 1. Bảy quyết định thiết kế (§1)

| Mã | Quyết định | Trạng thái | Căn cứ |
|---|---|---|---|
| D01 | Chỉ hợp đồng sinh hội viên và gói | ⚠️ **Một nửa** | UI đã gỡ ba lối vào (FE `b708785`). Nhưng `POST /api/v1/membership-plans/grant` và `POST /api/v1/memberships` **vẫn mở** |
| D02 | Xác nhận đủ tiền tự kích hoạt | ✅ **Xong** | `MembershipActivationService.kichHoatSauThanhToan` — không đòi `MEMBER_MANAGE` |
| D03 | `completed` phản ánh kết quả thật | ⚠️ **Một nửa** | Nhánh immediate-start đúng. Nhánh future-start chưa tồn tại |
| D04 | Định giá chỉ do backend | ✅ **Xong** | Preview và create dùng chung `ContractPricingCalculator`; `quoteDigest` đã chặn được ca thật |
| D05 | Quyền đến từ grant | ✅ **Xong về cơ chế** | `PermissionEvaluator` không có nhánh role name. Nhưng *mã quyền* khác thiết kế — xem §2 |
| D06 | Mọi lệnh ghi idempotent | ⚠️ **Một nửa** | Create/payment/grant/confirm đã idempotent. `operation_requests` thiếu `response_json`, `completed_at` |
| D07 | Không bán sản phẩm chưa sẵn sàng | ❌ **Chưa làm** | Chỉ kiểm `valid_from`/`valid_to`. Không kiểm duration, quota Family, benefit |

---

## 2. Vai trò và phân quyền (§4)

Thiết kế định nghĩa bốn mã quyền mới. **Không mã nào tồn tại** — cả trong catalog migration lẫn
trong mã kiểm tra:

| Mã thiết kế | Có trong catalog | Mã đang dùng thay thế |
|---|---|---|
| `CONTRACT_VIEW` | ❌ | `ORDER_CREATE` hoặc `SALES_WRITE` |
| `CONTRACT_CREATE` | ❌ | `ORDER_CREATE` |
| `CONTRACT_CONFIRM` | ❌ | `ORDER_CREATE` |
| `MEMBERSHIP_ACTIVATION_RETRY` | ❌ | không có — chưa có endpoint retry |

Tài liệu gọi đích danh vấn đề này: *"Thay cho việc mượn `ORDER_CREATE` để đọc."* Việc mượn mã
quyền khiến không tenant nào tách được "được xem hợp đồng" khỏi "được tạo đơn hàng".

Các mã còn lại (`PROMOTION_APPLY`, `PAYMENT_COLLECT`, `PAYMENT_CONFIRM`, `MEMBER_VIEW`,
`MEMBER_MANAGE`, `CONTRACT_DISCOUNT_MANUAL`) đều có trong catalog và được kiểm đúng scope CLB.

---

## 3. Luồng nghiệp vụ (§5)

### 3.1. Luồng chuẩn — 9 bước

| Bước | Trạng thái | Ghi chú |
|---|---|---|
| 1–4 Tạo, preview, chốt bán | ✅ | |
| 5 Ghi phiếu thu + allocation cùng lúc | ✅ | `PhanBoThanhToan`, sửa 24/09 |
| 6 Xác nhận, tính lại tổng thu | ✅ | Tính từ server, không nhận số từ FE |
| 7 Ký và cấp gói | ✅ | Ghi bằng chứng ký **trước** khi cấp — bắt buộc, vì `CONTRACT_SIGNED` đọc chính hợp đồng đó |
| 8 Kiểm P02 và kích hoạt | ⚠️ | Kích hoạt ✅. `scheduled` ❌. Entitlement phụ thuộc dữ liệu sản phẩm |
| 9 Hoàn tất + audit | ⚠️ | Audit ✅. **Outbox event ❌** |

### 3.2. Sáu nhánh nghiệp vụ

| Nhánh | Trạng thái |
|---|---|
| Thu một phần | ✅ `awaiting_payment`, Won ghi nhận, chưa sinh gói |
| Thu đủ, immediate start | ✅ Đã kiểm end-to-end |
| Thu đủ, **future start** | ❌ **Chưa có**. Không có `scheduled`, không có `allowFutureStart` |
| Thu đủ nhưng thiếu P02/benefit | ⚠️ Giữ `signed` + UI "Chờ kích hoạt" ✅, nhưng **không lưu block code** vào DB |
| Retry | ⚠️ Confirm replay ✅. **Không có endpoint retry-activation** |
| Gói miễn phí | ✅ Điều kiện `FREE_APPROVAL` có sẵn |
| Family | ✅ Một membership nhiều participant, quota snapshot |

---

## 4. Máy trạng thái (§6)

**Hợp đồng** — khớp thiết kế. Quy ước UI `signed + membership pending = Chờ kích hoạt` đã làm,
**suy ra** chứ không thêm cột (cùng cơ chế `cho-xac-minh`).

**Gói hội viên** — thiết kế liệt kê 7 trạng thái. Ràng buộc DB hiện tại:

```sql
ck_memberships_1 CHECK (status IN ('pending','active','frozen','expired','cancelled','exhausted'))
```

| Thiết kế | DB cho phép |
|---|---|
| pending, active, frozen, expired, cancelled | ✅ |
| **scheduled** | ❌ **DB từ chối** |
| **suspended** | ❌ **DB từ chối** |
| *(exhausted — có ở DB, không có trong tài liệu)* | thừa so với tài liệu |

→ Hỗ trợ future start bắt buộc phải có migration nới `ck_memberships_1`.

---

## 5. Định giá (§7)

| Yêu cầu | Trạng thái |
|---|---|
| Base trần = giá niêm yết đã gồm thuế | ✅ |
| Giảm dòng + giảm hợp đồng cộng chung, trần 30% | ✅ Sửa 24/09; trước đó lách được bằng giảm dòng |
| Đơn giá thực bán không làm base | ✅ |
| Preview và create cùng engine, cùng làm tròn | ✅ |
| `quoteDigest` phủ branch, version, qty, discount, tax, promotion | ✅ |
| Từ chối version hết hạn / khác tenant | ✅ Sửa 24/09 |
| Từ chối version **không đạt product readiness** | ❌ **Chưa có** |

**Snapshot (§7.3):** có đủ `listPriceGross`, `taxRate`, `finalUnitPrice`, `duration*`,
`activationPaymentRatio`, `maxParticipants`, `quotaPolicy`, promotion identity.
Thiếu **`benefit_template_version`**.

---

## 6. Thanh toán và phân bổ (§8)

| Yêu cầu | Trạng thái |
|---|---|
| Payment pending, chỉ tính khi confirmed | ✅ |
| Allocation ghi ngay lúc tạo payment | ✅ Sửa 24/09 — trước đó **không luồng nào ghi** |
| Tổng gross allocation = amount tuyệt đối | ✅ Phần dư dồn vào dòng cuối |
| Thuật toán §8.2 | ✅ Khớp từng dòng |
| **Refund giảm tổng đã thu + allocation âm** | ❌ **Chưa làm** — cố ý: quy tắc hoàn tiền tác động ngưỡng kích hoạt chưa ai chốt |
| **Khoá hàng contract/order khi xác nhận** | ❌ **Chưa có** — không `SELECT FOR UPDATE`, không `expectedVersion` |
| **Response `outcome` 5 giá trị** | ❌ Trả `daHoanTat` + `vuongMacKichHoat`, không có enum `PARTIAL/ACTIVATED/SCHEDULED/AWAITING_ACTIVATION/REPLAY` |

---

## 7. Sinh hội viên và kích hoạt (§9)

**§9.1 Quy tắc sinh** — ✅ đủ: tìm/tạo member, instance theo quantity, participant + branch
access + entitlement cùng unit of work, unique `(tenant, order_item, instance_no)`.

**§9.2 Tám điều kiện activation:**

| Điều kiện | Có |
|---|---|
| PACKAGE_STATUS, DURATION_DEFINED, FREE_APPROVAL, PAYMENT_RATIO, CONTRACT_SIGNED, NO_DEBT_BLOCK, START_DATE | ✅ |
| **BENEFITS_READY** | ❌ **Chưa có** |

Hệ quả đo được: 6 gói hiện tại có **0 `membership_entitlements`** vì không product version nào
khai `plan_benefits`. Không điều kiện nào chặn việc này, nên gói vẫn kích hoạt được mà không
mang quyền lợi gì.

**§9.3 Khi activation lỗi:**

| Yêu cầu | Trạng thái |
|---|---|
| Không hoàn tác payment | ✅ Có test khoá lại |
| Giữ contract `signed`, membership `pending` | ✅ |
| **Lưu `activationBlockCode` / `Detail` / `lastActivationAttemptAt`** | ❌ Lý do chỉ có trong response, **không lưu DB** — đóng tab là mất |
| **Phát event cảnh báo** | ❌ Không có outbox |
| **Retry activation** | ❌ Không có endpoint; chỉ có `/activate` thủ công đòi `MEMBER_MANAGE` |

---

## 8. Cấu hình (§11)

**§11.1 Product readiness — ❌ chưa làm gì.** Sáu kiểm tra thiết kế đòi trước khi cho bán:
price version, duration, Family quota, benefit, activation snapshot, branch mapping. Hiện chỉ
kiểm hiệu lực của price version.

**§11.2 P02 — ✅ đã cấu hình được** (`tools/configure_p02_activation.sql`), fail-closed đúng
thiết kế. Thiếu trường **`allowFutureStart`**; `ActivationPolicy` chưa có nó.

---

## 9. Dữ liệu (§12)

**Bảng lõi:** có đủ, trừ **`outbox_events`** (❌ không tồn tại).

**Cột khuyến nghị §12.2 — không cột nào tồn tại:**

```
memberships.activation_block_code        ❌
memberships.activation_block_detail      ❌
memberships.scheduled_activation_at      ❌
memberships.last_activation_attempt_at   ❌
order_items.benefit_template_version     ❌
contracts.activation_summary             ❌
operation_requests.request_digest        ⚠️ có payload_hash, tên khác
operation_requests.response_json         ❌
operation_requests.completed_at          ❌
```

---

## 10. API (§13)

| Endpoint | Trạng thái |
|---|---|
| `POST /contracts/preview` · `POST /contracts` · `GET /contracts` · `GET /contracts/{id}` · `POST /{id}/transition` · `POST /{id}/thanh-toan` · `POST /{id}/confirm-payment` · `GET /membership-plans/{id}/eligibility` | ✅ |
| **`POST /membership-plans/{id}/retry-activation`** | ❌ Chưa có |

**§13.2 Response** — cấu trúc khác thiết kế: tên trường tiếng Việt (`tongHopDong`, `daThu`,
`conPhaiThu`, `vuongMacKichHoat`) và **không có `outcome`**. FE đang suy ra thông báo từ
`daHoanTat` + `idempotentReplay` (3 nhánh) thay vì 5 outcome.

**§13.3 Endpoint phải đóng — 🔴 chưa đóng:**

| Endpoint | Hiện trạng | Thiết kế đòi |
|---|---|---|
| `POST /api/v1/membership-plans/grant` | **Mở** | 410 `MANUAL_MEMBERSHIP_DISABLED` |
| `POST /api/v1/memberships` | **Mở** (P01 chặn bằng config, không bằng thiết kế) | 410 |

Đây là chênh lệch nghiêm trọng nhất: UI đã gỡ nhưng API vẫn gọi được bằng HTTP.

---

## 11. Giao dịch và đồng thời (§14)

| Yêu cầu | Trạng thái |
|---|---|
| Không rollback sự thật tài chính vì activation lỗi | ✅ Có test |
| Bảng idempotency với digest | ⚠️ Có, thiếu response/completed_at |
| **Khoá hàng hoặc expectedVersion trước khi xác nhận tiền** | ❌ **Chưa có** |
| Unique index chống trùng | ✅ |
| Cùng key khác digest → `IDEMPOTENCY_CONFLICT` | ✅ |

**Rủi ro cụ thể của việc thiếu khoá:** hai lệnh `confirm-payment` đồng thời trên cùng hợp đồng
đều đọc thấy "chưa completed", cùng đi tới nhánh cấp gói. Unique index
`(tenant, order_item, instance_no)` sẽ chặn việc cấp trùng, nhưng một trong hai request sẽ đổ
bằng lỗi ràng buộc thay vì trả replay sạch sẽ. **Chưa có test đồng thời cho đường này.**

---

## 12. Bảo mật (§15)

| Kiểm soát | Trạng thái |
|---|---|
| Mutation theo `tenantId + id`, trả 404 | ✅ |
| Product version lookup theo tenant | ✅ Sửa 24/09 — trước đó `findById` trần |
| Không `hasRole('ADMIN')` ở endpoint mới | ✅ Màn Tài khoản dùng grant thật |
| Branch lấy server-side | ✅ |
| Redaction PII/mật khẩu trong audit | ✅ Có test |
| `contentHash` / `signedAt` chống sửa sau ký | ✅ |
| **Superuser bỏ qua RLS** | ⚠️ Production kết nối bằng role `postgres`; mọi policy RLS vô hiệu. Cách ly hiện chỉ do mã Java |

---

## 13. Giao diện (§16)

| Yêu cầu | Trạng thái |
|---|---|
| Form không tự tính giá, lấy từ preview | ✅ |
| Gỡ Thêm hội viên / Cấp gói từ đơn / deep-link | ✅ |
| Hiện "Chờ kích hoạt" + lý do khi bị chặn | ⚠️ Trạng thái ✅, **chưa hiện mã nguyên nhân và link tới gói** |
| **Nhãn `completed` là "Hoàn tất", KHÔNG phải "Đang hiệu lực"** | ❌ Hiện đang là **"Đang hiệu lực"** |
| Timeline: Báo giá → Thu tiền → Xác minh → **Kích hoạt** → Hoàn tất | ❌ Hiện là Báo giá → Thu tiền → Xác minh → Phát hành&ký → Hiệu lực |
| Thông báo phân biệt 5 outcome | ⚠️ Mới 3 nhánh |
| Badge gói tách 6 mức | ❌ Chưa |
| Tab Quyền lợi nêu lỗi cấu hình khi trống | ❌ Chưa |

Hai dòng ❌ đầu là **mâu thuẫn trực tiếp với tài liệu**: tài liệu nói trạng thái `active` thuộc
về *gói*, hợp đồng chỉ "Hoàn tất". Nhãn hiện tại tái tạo đúng sự nhầm lẫn mà thiết kế muốn xoá.

---

## 14. Quan sát và đối soát (§17) — ❌ chưa có gì

Không metric nào trong 7 tín hiệu, không job đối soát nào trong 5 truy vấn. Cụ thể là **không
có cách phát hiện** `completed_contract_without_active_package` — chính lỗi vừa sửa hôm nay.

---

## 15. Tiêu chí nghiệm thu (§20)

| # | Tiêu chí | |
|---|---|---|
| 1 | Không có đường UI **hoặc API** tạo hội viên/gói ngoài hợp đồng | ❌ API còn mở |
| 2 | Preview và create cùng tổng; mọi khoản giảm chung trần | ✅ |
| 3 | Payment phân bổ đầy đủ ngay khi tạo, chỉ counted khi confirmed | ✅ |
| 4 | Thu thiếu không sinh gói; thu đủ sinh đúng số instance | ✅ |
| 5 | Immediate-start: một luồng người dùng → active + completed | ✅ |
| 6 | Future-start: gói scheduled | ❌ |
| 7 | Activation bị chặn không mất payment; contract không "Hoàn tất" | ✅ |
| 8 | Replay không tạo thêm bản ghi nào | ⚠️ Đúng cho contract/payment/membership; **chưa có test cho entitlement/participant** |
| 9 | Thao tác chéo tenant/branch bị từ chối | ✅ |
| 10 | Mỗi gói active có participant, branch access **và entitlement** | ❌ 0 entitlement |
| 11 | UI không gọi contract completed là "Đang hiệu lực" | ❌ |
| 12 | Dashboard đối soát không còn completed + pending package | ❌ Không có dashboard |

**5/12 đạt, 2/12 một phần, 5/12 chưa đạt.**

---

## 16. Đề xuất thứ tự làm

Xếp theo *chi phí nếu không làm*, không theo độ khó.

**Nhóm A — chặn nghiệm thu, nên làm trước**

1. **Đóng hai endpoint thủ công** → 410 `MANUAL_MEMBERSHIP_DISABLED`. Nhỏ, và là tiêu chí §20
   dòng 1. Cần tách "service nội bộ" khỏi "endpoint công khai" vì luồng hợp đồng vẫn gọi
   `MembershipGrantService`.
2. **Product readiness + `BENEFITS_READY`**. Không có nó thì tiêu chí §20 dòng 10 không bao giờ
   đạt, và gói active vẫn có thể trống quyền lợi. Cần cả dữ liệu `plan_benefits` cho 3 sản phẩm
   E2E hiện có.
3. **Đổi nhãn UI**: `completed` → "Hoàn tất", timeline thêm bước "Kích hoạt". Rẻ nhất trong
   nhóm và xoá đúng sự nhầm lẫn mà cả tài liệu lẫn các lượt kiểm thử đều chỉ ra.

**Nhóm B — cần cho vận hành thật**

4. **Lưu `activation_block_code` + endpoint retry-activation** (kèm mã quyền
   `MEMBERSHIP_ACTIVATION_RETRY`). Hiện lý do chặn chỉ sống trong một response.
5. **Khoá hàng khi confirm-payment** + test đồng thời.
6. **Job đối soát** — ít nhất `completed contract có pending package` và `payment thiếu
   allocation`. Hai truy vấn SQL, phát hiện đúng hai lỗi đã xảy ra thật.

**Nhóm C — tính năng và chuẩn hoá**

7. Future start: migration nới `ck_memberships_1`, `scheduled_activation_at`, `allowFutureStart`.
8. Chuẩn hoá `outcome` 5 giá trị trong response + 5 nhánh thông báo FE.
9. Mã quyền `CONTRACT_VIEW/CREATE/CONFIRM` thay cho việc mượn `ORDER_CREATE`.
10. `outbox_events` + metric.

---

## 17. Giới hạn của bản rà soát này

- Đối chiếu ở mức **mã nguồn và schema**. Không chạy lại toàn bộ ma trận kiểm thử §18.
- Các mục đánh ✅ dựa trên mã hiện có và các lần kiểm end-to-end đã ghi trong
  `CRM_Implementation_Evidence_HopDong_KhuyenMai.md`; **không phải** lượt kiểm thử UI mới.
- Phần §10 (Family sau bán: thêm người, chuyển người) và §19 (kế hoạch chuyển đổi) chỉ rà ở mức
  có/không, chưa đánh giá chi tiết vì nằm ngoài các thay đổi gần đây.
