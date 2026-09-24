# Ma trận nghiệm thu §20 — lần 2

**Ngày:** 25/09/2026
**Tài liệu đích:** `Thiet-ke-he-thong-tao-hop-dong-va-hoi-vien.docx` (v1.0)
**Mốc mã nguồn:** BE `1f5c6c3`, FE `66ffb30`
**Lần 1:** `Ra-soat-doi-chieu-thiet-ke-24-09.md` — **5/12 đạt, 2 một phần, 5 chưa đạt**
**Kiểm thử:** 697 PASS (`./mvnw test -Dcrm.test.db=true`), 0 skip. FE: `tsc` sạch, `eslint`
sạch, `next build` thành công.

---

## 0. Kết quả

| # | Tiêu chí | Lần 1 | Lần 2 | Căn cứ |
|---|---|---|---|---|
| 1 | Không có đường UI **hoặc API** tạo hội viên/gói ngoài hợp đồng | ❌ | ✅ | Hai endpoint trả 410 `MANUAL_MEMBERSHIP_DISABLED` |
| 2 | Preview và create cùng tổng; mọi khoản giảm chung trần | ✅ | ✅ | `ContractPricingCalculator` dùng chung |
| 3 | Payment phân bổ đầy đủ ngay khi tạo, chỉ counted khi confirmed | ✅ | ✅ | `PhanBoThanhToan` |
| 4 | Thu thiếu không sinh gói; thu đủ sinh đúng số instance | ✅ | ✅ | `ContractPaymentConfirmationServiceTest` |
| 5 | Immediate-start: một luồng người dùng → active + completed | ✅ | ✅ | `batDauNgayLucNayThiActive` |
| 6 | Future-start: gói `scheduled` | ❌ | ✅ | V12 + `hieuLucTuongLaiThiScheduled` |
| 7 | Activation bị chặn không mất payment; contract không "Hoàn tất" | ✅ | ✅ | `chanKichHoatKhongCuonLaiTien` |
| 8 | Replay không tạo thêm bản ghi nào | ⚠️ | ✅ | Ca replay kiểm cả 5 bảng + member provisioning |
| 9 | Thao tác chéo tenant/branch bị từ chối | ✅ | ✅ | `RowLevelSecurityIT`, `CustomerScopeIT` |
| 10 | Mỗi gói active có participant, branch access **và** entitlement | ❌ | ✅ | `BENEFITS_READY` chặn; view đối soát phát hiện |
| 11 | UI không gọi contract completed là "Đang hiệu lực" | ❌ | ✅ | Nhãn là "Hoàn tất"; timeline có bước "Kích hoạt" |
| 12 | Dashboard đối soát không còn completed + pending package | ❌ | ✅ | Màn `/doi-soat`, 6 tín hiệu, `DoiSoatViewIT` 12 ca |

**12/12 về mặt CƠ CHẾ.** Xem §2 trước khi sign-off: cơ chế đủ, nhưng dữ liệu hiện có chưa
sạch, và một số việc phải chạy bằng tay.

---

## 1. Bằng chứng cho từng tiêu chí đã đổi

### #1 — endpoint thủ công (Giai đoạn 1, `4f7122b`)

`POST /api/v1/memberships` và `POST /api/v1/membership-plans/grant` đều trả 410 với mã
`MANUAL_MEMBERSHIP_DISABLED`. `@RequestBody(required = false)` đặt việc từ chối TRƯỚC bước
validate, nên một payload sai vẫn nhận đúng 410 chứ không phải 422 — client biết đây là
endpoint đã đóng, không phải một lần gửi sai.

`MembershipGrantService` vẫn được luồng hợp đồng gọi: thứ bị đóng là endpoint công khai, không
phải service.

### #6 — `scheduled` (Giai đoạn 5, V12)

Trước đó gói hẹn ngày được đặt thẳng `active` với `valid_from` ở tương lai. Mọi chỗ hỏi "gói
sống chưa" bằng `status = 'active'` đều trả lời sai. Check-in và booking đúng, nhưng đúng vì
chúng kèm `valid_from <= now` — và điều đó **che mất** cái sai của hơn bốn mươi chỗ còn lại.

`MembershipScheduleService` + job 5 phút đưa gói tới hạn sang `active`; job tự khoá bằng
`pg_try_advisory_xact_lock`, mỗi gói một transaction `REQUIRES_NEW`.

**Một lỗi tự gây ra và tự bắt được, đáng ghi lại:** hai lời gọi `OffsetDateTime.now()` riêng
biệt khiến `validFrom.isAfter(luc)` luôn đúng, tức **mọi** lần kích hoạt tức thì cho ra
`scheduled` — gói không bao giờ sống. Nó hiện ra dưới dạng một bài test **chập chờn**
(`windowIsHalfOpenAndIncludesBonus`), không phải một bài test đỏ hẳn, vì đôi khi hai lời gọi
rơi vào cùng một khoảnh khắc. Đã sửa bằng một phép đọc đồng hồ cho cả quyết định, và chạy lại 5
lượt để xác nhận hết chập chờn.

### #8 — replay (Giai đoạn 7)

Ca replay cũ chỉ kiểm `memberships` và `usage_ledger`. Nay kiểm **cả năm** bảng mà
`createInstance` ghi vào, cộng `memberProvisioningService`. Một lượt replay ghi thêm một
participant hoặc một entitlement thì gói có hai người sử dụng, hoặc quyền lợi gấp đôi — và
không ca nào bắt được.

### #10 — gói sống phải có đủ dữ liệu (Giai đoạn 2)

Hai lớp:

- **Đầu luồng:** `ProductReadinessService` chặn việc BÁN một phiên bản chưa khai
  `plan_benefits` (8 mã vi phạm, dùng chung cho preview và create).
- **Cuối luồng:** `ConditionCode.BENEFITS_READY` chặn việc KÍCH HOẠT một gói 0 quyền lợi.

Lớp đầu mặc định chạy thử, không chặn — bật ngay sẽ dừng bán cả danh mục. Lớp cuối chặn thật.

### #11 — nhãn UI

Đã đạt từ trước lần rà soát này: `hopDong.trangThai.dang-hieu-luc` = **"Hoàn tất"**, và
timeline có bước riêng `hopDong.buoc.kichHoat`. Lần 1 đánh ❌ là **sai** — tôi ghi nhận lại
cho đúng.

### #12 — dashboard đối soát (Giai đoạn 6)

Màn `/doi-soat` với 6 tín hiệu, mỗi tín hiệu một lỗi **đã xảy ra thật** trong đợt này. Là view
chứ không phải bảng kết quả: bảng cần job ghi, và job có thể chết lặng — đúng loại lỗi mà phần
đối soát sinh ra để bắt.

`DoiSoatViewIT`: 12 ca, mỗi ca **dựng** đúng cái lỗi rồi kiểm view đếm được nó, **và** kiểm dữ
liệu đúng không bị đếm. Một view báo động giả liên tục cũng dẫn tới cùng kết cục: không ai nhìn
nữa.

---

## 2. Bảng đối soát chạy trên dữ liệu THẬT — và nó không sạch

V11–V14 đã được diễn tập trên CSDL local (dữ liệu thật của các lượt kiểm thử 22–24/09), trong
một transaction rồi rollback. Bốn migration áp sạch, không abort. Bảng đối soát nói:

| Tín hiệu | Số |
|---|---|
| `HOP_DONG_HOAN_TAT_GOI_CHUA_SONG` | **6** |
| `GOI_SONG_THIEU_DU_LIEU` | **3** |
| `PHIEU_THU_CHUA_PHAN_BO` | 0 |
| `PHAN_BO_LECH` | 0 |
| `GOI_HEN_QUA_HAN` | 0 |
| `GOI_MAC_KICH_HOAT` | 0 |

Chi tiết:

```
HD-00002 → MEM-000001 pending      MEM-000007 active, 0 quyền lợi
HD-00008 → MEM-000002 pending      MEM-000008 active, 0 quyền lợi
HD-00016 → MEM-000003 pending      MEM-000009 active, 0 quyền lợi
HD-00021 → MEM-000006 pending
HD-00022 → MEM-000004 pending
HD-00023 → MEM-000005 pending
```

**Đây là bằng chứng bảng đối soát hoạt động, không phải một lỗi mới.** Chín bản ghi này sinh ra
trước các thay đổi của đợt này và trước đó không có cách nào phát hiện ngoài việc nhìn bằng
mắt. Một truy vấn giờ tìm ra cả chín.

**Cả chín đều là dữ liệu kiểm thử trên CSDL local.** Cách xử lý:

- Sáu gói `pending`: khai `plan_benefits` (đã làm cho hai sản phẩm E2E), rồi bấm
  **"Thử kích hoạt lại"** ở màn Hội viên — nhưng cần cấp `MEMBERSHIP_ACTIVATION_RETRY` trước.
- Ba gói `active` 0 quyền lợi: **không có lệnh tự động**. Entitlement được chụp lúc CẤP gói, và
  không có đường nào cấp lại quyền lợi cho một gói đã sống mà không phải một lệnh mới. Với dữ
  liệu kiểm thử, cách rẻ nhất là xoá và bán lại. Với dữ liệu thật thì đây là một quyết định
  nghiệp vụ cần chốt — tôi **không** tự viết lệnh backfill quyền lợi cho gói đang chạy.

---

## 3. Việc phải chạy bằng tay trước khi sign-off thật

Không cái nào là thay đổi mã; tất cả là dữ liệu hoặc cấu hình, và mỗi cái là một quyết định của
chủ dự án chứ không phải hệ quả của một lần deploy.

| Thứ tự | Lệnh | Vì sao không tự động |
|---|---|---|
| 1 | Khởi động lại app để Flyway áp V11–V14 | CSDL local đang ở V10 |
| 2 | `tools/grant_activation_retry.sql` | Cấp `MEMBERSHIP_ACTIVATION_RETRY`; chưa chạy thì nút "Thử kích hoạt lại" trả 403 — đúng thiết kế |
| 3 | `tools/grant_contract_permissions.sql` | Cấp `CONTRACT_VIEW/CREATE/CONFIRM`. Chạy xong KHÔNG đổi hành vi của ai; nó mở đường để gỡ mã cũ sau |
| 4 | `tools/product_readiness_report.sql` | Xem danh sách sẽ bị chặn TRƯỚC khi bật gate |
| 5 | `tools/enable_product_readiness.sql` | Bật chặn bán sản phẩm chưa sẵn sàng. Script tự từ chối chạy khi danh mục còn thiếu |

Bước 3 là điều kiện của một thay đổi mã **sau này**: gỡ phần mã cũ trong `QuyenHopDong`. Truy
vấn cuối của script phải trả 0 dòng trước khi gỡ.

---

## 4. Những gì CỐ Ý không làm

| Việc | Vì sao |
|---|---|
| Refund / hoàn tiền | Chủ dự án chốt để ngoài đợt này cho tới khi rõ hoàn tiền có đình chỉ hay thu hồi gói |
| `outbox_events` | Sáu view đối soát đã trả lời được các câu §17 đặt ra. `outbox_events` là hạ tầng cho việc phát sự kiện ra ngoài — chưa có ai tiêu thụ, nên nó sẽ là một bảng không ai đọc |
| Backfill quyền lợi cho gói đang `active` | Entitlement được chụp lúc cấp. Viết lệnh sửa quyền lợi của một gói đang chạy là tự đặt ra chính sách "quyền lợi có thể đổi sau khi bán" |
| Gỡ mã quyền cũ (`ORDER_CREATE`/`SALES_WRITE`) khỏi `QuyenHopDong` | Phải chạy bước 3 ở §3 trước, nếu không mọi người mất quyền vào màn Hợp đồng ở thời điểm deploy |
| Bật `productReadiness.enforced` mặc định | Sẽ dừng bán toàn bộ danh mục hiện có. Là quyết định vận hành, có script riêng kèm chốt chặn |

---

## 5. Còn tồn, không thuộc phạm vi thiết kế này

- **Mật khẩu production `uOA2mltUh3j7zAz8` chưa được đổi.** Nó nằm trong git history và trong
  log phiên làm việc. Việc này đã treo qua nhiều lượt và không có gì trong đợt này xử lý nó.
- Production cũng kết nối bằng superuser `postgres`, nên RLS **không có hiệu lực** ở đó.
- `tools/backfill_payment_allocations.sql` chưa chạy cho phiếu thu số 6.
- **Chưa có gì chạm vào production.** Toàn bộ diễn tập ở trên chạy trên CSDL local và CSDL test.

---

## 6. Giới hạn của bản nghiệm thu này

- Mọi kết luận dựa trên **mã nguồn, schema và 697 bài test tự động**. Đây **không phải** một
  lượt kiểm thử UI end-to-end mới.
- Tiêu chí #5 và #6 được kiểm ở tầng service (`MembershipActivationServiceTest`), không phải
  bằng một lượt bấm thật qua trình duyệt.
- Job `MembershipScheduleJob` chưa từng chạy trong môi trường thật: nó được kiểm bằng
  `MembershipScheduleServiceTest` ở tầng service, và phần khoá nhiều-instance thì dựa trên
  `pg_try_advisory_xact_lock` — cùng primitive mà `ConcurrencyIT` đã chứng minh trên kết nối
  PostgreSQL thật, nhưng **không phải** qua chính lớp job.
- §10 (Family sau bán) và §19 (kế hoạch chuyển đổi) vẫn chỉ được rà ở mức có/không, như lần 1.
