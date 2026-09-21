# VLF Alpha Management (vfl-web)

Hệ thống quản lý và vận hành chuỗi câu lạc bộ thể hình thương mại **VFL (Vietnam Fitness Leaders) / The A Fitness**.

Ứng dụng phục vụ toàn diện các bộ phận vận hành: Ban giám đốc, Quản lý CLB, Lễ tân / Thu ngân, Tư vấn viên (Sales), Huấn luyện viên (PT/Coach) và Kế toán.

---

## 🚀 Công nghệ & Kiến trúc (Tech Stack)

- **Framework**: [Next.js 16.3 (App Router)](https://nextjs.org/) + [React 18](https://react.dev/) + [TypeScript 5](https://www.typescriptlang.org/)
- **Styling**: [Tailwind CSS 3.4](https://tailwindcss.com/)
  - Hệ thống Design Tokens đặt tên theo ngữ nghĩa: `brand`, `brand-ink`, `brand-soft`, `surface`, `ink`, `muted`, `line`, `ok`, `warn`, `bad`, `pill`.
  - Phông chữ chuẩn: **Inter** (bắt buộc subset `vietnamese` tránh lỗi phông dấu tiếng Việt).
- **Quản lý dữ liệu (Server State)**: [TanStack React Query v5](https://tanstack.com/query/latest)
  - Tự động cache dữ liệu, refetch khi quay lại cửa sổ, hỗ trợ dọn cache khi chuyển phiên/cơ sở.
- **UI & Modal Primitives**: [@radix-ui/react-dialog](https://www.radix-ui.com/)
- **Icon**: [Lucide React](https://lucide.dev/)
- **Bảo mật & Điều hướng**:
  - `src/proxy.ts`: Proxy/Middleware của Next 16 kiểm soát cơ chế Token kép (`access_token`, `refresh_token`).
  - Phân quyền theo cấp bậc vai trò (RBAC): `ceo` > `director` > `manager` > `accountant` > `leader` > `coach` > `staff` > `ctv`.
- **Đa ngôn ngữ (i18n)**:
  - Song ngữ Tiếng Việt (`vi`) & Tiếng Anh (`en`) lưu trong Cookie, đọc trực tiếp trên Server Component tránh chớp layout.

### 📦 Gói nội bộ tự phát triển (`src/packages/`)
- **`signature-pad`**: Khung vẽ và xuất chữ ký số điện tử trên Canvas cảm ứng/chuột, xuất ảnh PNG Base64 đính kèm hợp đồng.
- **`vietqr`**: Thuật toán sinh payload EMVCo và render mã VietQR động theo thông tin tài khoản ngân hàng của từng chi nhánh CLB.
- **`xlsx-writer`**: Thư viện xuất bảng tính Excel `.xlsx` thuần Client-side dung lượng nhẹ, đóng gói ZIP chuẩn XML không cần thư viện bên thứ 3 cồng kềnh.

---

## 📌 Các Phân hệ Chức năng Chính (Modules)

### 1. 📊 Tổng quan & Báo cáo (`/tong-quan`)
- **Khối hôm nay**: Thống kê nhanh hội viên check-in, số buổi tập, hợp đồng mới trong ngày.
- **Bộ chỉ số kỳ**: Doanh thu, doanh thu tại quầy, số hợp đồng phát hành, hội viên mới, buổi tập, công nợ còn phải thu.
- **Biểu đồ cột & Bảng Top sản phẩm**: Doanh thu theo từng ngày và nhóm dịch vụ bán chạy (dành cho Trưởng nhóm trở lên).

### 2. 🎯 Khách hàng tiềm năng (`/lead`)
Màn dựng theo **Lead Flow 8 stage** (schema sau migration `20260916_lead_flow_alignment`):
Page / Báo cáo Data → `new` → `caring` → `booked` → `visited` → `trial_club` / `trial_pt` → `won` (Done MBS/PT) | `lost` (Không đăng ký) → đổ về MBS.
- **Thanh Lead Flow**: 7 bước kèm số lead ở mỗi bước và nguồn vào (Page / Báo cáo Data); bấm một bước để lọc. Bước 7 cảnh báo lead đã chốt mà chưa về MBS.
- **Cần xử lý**: *Hẹn hôm nay*, *Quá hạn chăm sóc*, *Chưa giao sale*, *Chưa có số*, *Lệch dữ liệu* (stage không khớp lịch hẹn / lượt đến / buổi tập thử / hợp đồng, theo `v_lead_funnel`).
- **Danh sách**: tìm theo tên, mã khách, SĐT, Facebook; lọc nguồn, sale; sắp xếp theo việc tới hạn. Hai kiểu xem **Bảng** (chọn nhiều để chia bài) và **Kanban** theo bước. Mỗi dòng có cột *Việc kế tiếp*.
- **Chi tiết lead**: tiến trình 7 bước có mốc thời gian, **Bước tiếp theo** đổi theo stage (giao sale → đặt hẹn → xác nhận đến / dời / vắng → đặt tập thử Club hoặc PT → ghi kết quả → chốt bằng hợp đồng đã thu tiền → tự đổ về MBS; *Không đăng ký* có ở mọi bước), dữ liệu thực tế, dòng thời gian kèm ô ghi hoạt động, và hồ sơ khách.
- **Thêm lead**: chọn nguồn Page / Báo cáo Data, chỉ cần SĐT hoặc Facebook (tự tính *Có số / Chưa có số*), dò khách cũ theo SĐT / PSID để không tạo trùng, tuỳ chọn walk-in đi thẳng tới *Đã lên CLB*.
- **Dữ liệu**: `features/lead/api.ts` là hợp đồng API, gọi backend Spring thật (`/api/v1/lead`) qua proxy `/api/*`. `mockApi.ts` / `mockData.ts` không còn được dùng. Luật chuyển bước nằm ở `features/lead/flow.ts`.

### 3. 👥 Hội viên (`/hoi-vien`)
- Danh sách hội viên phân trang, tìm kiếm debounce.
- Lọc theo trạng thái: *Đang hoạt động*, *Bảo lưu*, *Hết hạn*, *Đã huỷ*.
- Drawer xem chi tiết hồ sơ, gói tập đang kích hoạt, form chỉnh sửa và chuyển đổi trạng thái.

### 4. 👔 Nhân viên & Phân quyền (`/nhan-vien`)
- **Danh bạ**: Quản lý thông tin nhân viên, cơ sở làm việc, trạng thái hợp đồng lao động.
- **Ma trận phân quyền (RBAC Matrix)**: Bảng hiển thị trực quan các đặc quyền tương ứng với từng cấp bậc nhân sự.

### 5. 🏷️ Sản phẩm & Khuyến mãi (`/san-pham`)
Màn gồm ba tab: **Danh mục**, **Bảng giá** và **Khuyến mãi**, dựng theo đúng **Bảng giá chuẩn** đang dùng ở CLB (62 mã).

**Mô hình sản phẩm** — ba trục phân loại:
- **Loại thẻ**: `MBS` (thẻ hội viên), `PT` (gói huấn luyện viên riêng), `Bán lẻ` (vé ngày, combo, trị liệu) — đúng cột *LOẠI THẺ* của sổ doanh số.
- **Loại hình tập** (chỉ MBS): `Gym & Class`, `Class`, `Gym` — cùng kỳ hạn nhưng ba mức giá, nên bảng giá tách thành ba mã (MBS03 / MBSC03 / MBSG03).
- **Nhóm PT**: 1 kèm 1, 1 kèm 2, Smart (30 phút), ưu đãi đặc biệt (PT Start, giới hạn một lần mỗi khách).

**Bốn khái niệm giá**, đừng lẫn:

| | |
|---|---|
| **Giá niêm yết** | Giá bảng, **chưa VAT**. Mọi phép tính nội bộ chạy trên số này. |
| **VAT 8%** | Giá khách trả = niêm yết × 1.08, **tính chứ không lưu** để hai con số không bao giờ lệch. |
| **Giá sàn** | Mức bán thấp nhất — ranh giới **tài chính**, chỉ Giám đốc trở lên đặt. |
| **Ưu đãi tối đa** | Trần giảm 10/20/30/35% theo kỳ hạn — ranh giới **thương mại**. Sale chạm cái nào trước thì dừng ở đó. |

- **Thanh nhóm**: ba loại thẻ kèm số món và số đang bán; **tích chọn được nhiều nhóm** cùng lúc.
- **Cần xử lý**: *Chưa đặt giá sàn*, *Khuyến mãi phá sàn*, *Biên mỏng* (dưới 15%), *Ngừng bán* — cả bốn đều đọc từ danh mục và bảng giá, không cần doanh số. Đếm và lọc trên **toàn danh mục** qua `GET /san-pham/tong-quan`.
- **Công cụ**: tìm bỏ dấu; ba ô **tích chọn** (trạng thái, loại hình tập, CLB) chọn được nhiều giá trị và tự đẩy mục đã chọn lên đầu mỗi lần mở; sắp xếp theo nhóm / tên / giá / mới thêm; hai kiểu xem **Bảng** và **Thẻ**; xuất Excel theo đúng bộ lọc đang chọn.
- **Bảng danh mục**: mỗi dòng có giá khách trả (kèm giá chưa VAT), ưu đãi tối đa, giá sàn, biên, giá tốt nhất sau khuyến mãi, phạm vi CLB. Gói PT hiện thêm **đơn giá/buổi**, gói gia đình hiện **giá/người**.
- **Chi tiết sản phẩm**: khối giá (khách trả / chưa VAT / biên, rồi giá sàn / ưu đãi tối đa / *thấp nhất được bán*), khối khuyến mãi đang áp (giá ra của từng chương trình, đánh dấu chương trình phá sàn hoặc vượt trần ưu đãi), quy cách và phạm vi CLB.
- **Một sản phẩm bán ở nhiều CLB**: `locationIds` là danh sách và ô chọn CLB trong form là **tích chọn** — thẻ `PP.*` dùng chung ba CLB nên đắt hơn thẻ thường.
- **Tab Bảng giá**: mỗi chương trình đang chạy là một cột giá, cột cuối là *Giá tốt nhất* — mức thấp nhất **không** phá sàn; xuất `.xlsx` bằng gói `xlsx-writer`.
- **Tab Khuyến mãi**: giảm theo % hoặc số tiền, phạm vi sản phẩm chọn bằng ô tích chọn có lọc (mở ra là thấy ngay các sản phẩm đã chọn ở đầu danh sách), số ngày còn lại, cảnh báo số sản phẩm bị kéo xuống dưới giá sàn. Dòng xếp theo trạng thái: đang chạy → sắp tới → tạm dừng → hết hạn.
- **Không có doanh số trên màn này**: đã bán bao nhiêu, doanh thu bao nhiêu là việc của màn Báo cáo & thống kê. Endpoint `GET /san-pham/thong-ke` (gộp hợp đồng đã thu tiền và giao dịch quầy) vẫn sẵn cho màn đó dùng. Hàng bán tại quầy lấy thẳng từ danh mục (nhóm Bán lẻ đang bán) nên giá quầy và bảng giá là một.

### 6. 📅 Đặt lịch & Lịch tập (`/dat-lich`)
- Lịch biểu theo tuần trực quan. Lọc theo lớp nhóm, PT 1-1, kiểm tra thể lực InBody.
- Điều phối slot tập: Giữ chỗ, chốt chỗ, đưa vào danh sách chờ (waitlist), hủy buổi.
- Cơ chế kiểm tra chống trùng lịch huấn luyện viên.

### 7. 🏪 Bán hàng tại quầy POS (`/ban-hang/quay`)
- **Quản lý ca trực**: Mở ca nhập tiền mặt đầu ca, thanh hiển thị tiền mặt thực tế trong két, phát hiện ca mở muộn theo khung giờ.
- **Bán vé & Sản phẩm**: Giỏ hàng nhanh, thanh toán tiền mặt hoặc quét VietQR động.
- **Lịch sử & Huỷ giao dịch**: Bắt buộc nhập lý do hủy phiếu.
- **Bàn giao ca & Chốt ngày**: Đối soát tiền thực đếm so với phần mềm tính toán, giải trình chênh lệch.

### 8. 🔍 Giám sát ca trực (`/ban-hang/giam-sat-ca`)
- Dành cho Quản lý CLB / Giám đốc giám sát mạch tiền mặt liên tục giữa các ca nối tiếp.
- Phát hiện lệch tiền bàn giao ca, danh sách ca cần chú ý, sổ giao dịch tổng hợp toàn bộ điểm bán.

### 9. 📝 Hợp đồng (`/ban-hang/hop-dong`)
- Máy trạng thái chứng từ: `Báo giá` ➔ `Thu tiền` ➔ `Xác minh` ➔ `Phát hành & Ký` ➔ `Hiệu lực` (hoặc `Đã hủy`).
- Tích hợp **Ký điện tử tại chỗ** qua canvas chữ ký số.
- Thu tiền từng đợt, hỗ trợ thanh toán VietQR với số tài khoản chỉ định riêng theo từng CLB.

---

## 📁 Cấu trúc Thư mục Dự án

```text
vfl-web/
├── public/                     # Tài nguyên tĩnh (favicon, logo, icons)
├── src/
│   ├── app/                    # Next.js App Router
│   │   ├── (app)/              # Nhóm trang nội bộ (đã xác thực)
│   │   │   ├── tong-quan/      # Màn hình Dashboard
│   │   │   ├── lead/           # Màn hình Quản lý Lead
│   │   │   ├── hoi-vien/       # Màn hình Hội viên
│   │   │   ├── nhan-vien/      # Màn hình Nhân viên
│   │   │   ├── san-pham/       # Màn hình Sản phẩm & Khuyến mại
│   │   │   ├── dat-lich/       # Màn hình Lịch tập
│   │   │   └── ban-hang/       # POS quầy, Giám sát ca & Hợp đồng
│   │   ├── dang-nhap/          # Trang đăng nhập
│   │   ├── api/                # Route handlers & proxy backend
│   │   ├── globals.css         # CSS gốc & cấu hình Design Tokens
│   │   ├── layout.tsx          # Root Layout (i18n, Providers)
│   │   └── proxy.ts            # Middleware bảo vệ route & session
│   ├── components/             # Components dùng chung
│   │   ├── auth/               # SessionProvider, Can, LogoutButton
│   │   ├── shell/              # AppShell, Topbar, LocationProvider, Navigation
│   │   └── ui/                 # Button, Card, Drawer, Table, Pill, Toast,...
│   ├── features/               # Module chức năng (Domain Features)
│   │   ├── tong-quan/
│   │   ├── lead/
│   │   ├── hoi-vien/
│   │   ├── nhan-vien/
│   │   ├── san-pham/
│   │   ├── dat-lich/
│   │   ├── ban-hang-quay/
│   │   └── hop-dong/
│   ├── lib/                    # Thư viện tiện ích
│   │   ├── api/                # Axios/Fetch client & xử lý mã lỗi
│   │   ├── auth/               # Phân quyền, cookie & vai trò
│   │   ├── format/             # Định dạng tiền tệ VND, ngày tháng, tên
│   │   ├── i18n/               # Từ điển vi.json, en.json & engine dịch thuật
│   │   └── locations.ts        # Cấu hình chi nhánh CLB & tài khoản ngân hàng
│   └── packages/               # Thư viện nội bộ độc lập
│       ├── signature-pad/      # Canvas chữ ký số điện tử
│       ├── vietqr/             # Chuẩn hóa mã VietQR ngân hàng
│       └── xlsx-writer/        # Xuất file Excel không phụ thuộc
├── tools/                      # Script công cụ bổ trợ
│   ├── mock-dotnet.mjs         # Giả lập Backend .NET API
│   └── quet-chuoi-viet.mjs     # Script kiểm tra chuỗi i18n chưa dịch
├── tailwind.config.ts          # Thiết lập Design tokens & màu sắc
├── tsconfig.json               # Cấu hình TypeScript Strict mode
└── package.json                # Dependencies & scripts
```

---

## 🛠️ Hướng dẫn Khởi chạy (Getting Started)

### 1. Cài đặt Dependencies
```bash
npm install
```

### 2. Chạy Backend
**Backend thật (Spring — VLF_CRM_Backend)**: cần Redis đang chạy, rồi trong thư mục backend:
```bash
mvnw spring-boot:run
# API tại http://localhost:8080/api/v1 — .env.local: DOTNET_API_URL=http://localhost:8080/api/v1
```
Hiện backend mới có API cho màn **Khách tiềm năng**. Đăng nhập bằng email nhân viên và mật khẩu của tài khoản trong DB.

**Backend giả lập (Mock server)** — cấp dữ liệu mẫu cho các màn backend chưa làm API:
```bash
npm run mock
# Server chạy tại http://localhost:5099 — đổi chỗ khác bằng MOCK_API_URL trong .env.local
```
`npm run dev` tự bật mock này nếu cổng 5099 còn trống, nên bình thường không phải chạy tay.

**Màn nào lấy dữ liệu ở đâu** — khai báo tại `src/lib/manHinh.ts`:

| | |
|---|---|
| Màn trong `MAN_CO_API` (hiện có `/lead`) | proxy `/api/*` → backend Spring thật |
| Các màn còn lại | proxy `/api/*` → mock, có dải nhắc **Dữ liệu mẫu** ở đầu màn |

Mọi màn đều vào được. Phiên đăng nhập luôn là phiên thật: proxy gửi kèm hồ sơ người dùng sang mock (header `x-mock-user`), mock chuyển dữ liệu mẫu sang đúng CLB của người đó nên bộ lọc CLB và phân quyền vẫn diễn đúng. Backend làm xong API cho nhóm nào thì thêm `href` của màn đó vào `MAN_CO_API` — định tuyến, dải nhắc và trang mặc định tự đổi theo, không sửa chỗ nào khác.

Tắt hẳn mock bằng `NO_MOCK=1 npm run dev` hoặc `npm run dev:next`; khi đó màn chưa nối API báo 503 kèm lời nhắc thay vì hiện dữ liệu.

### 3. Chạy Frontend Next.js ở môi trường Development
```bash
npm run dev
# Mở trình duyệt tại http://localhost:3000
```

### 4. Kiểm tra mã nguồn (Type Check, Lint & Build)
Lệnh kiểm tra toàn diện chất lượng mã trước khi commit/deploy:
```bash
npm run kiem-tra
# Chạy đồng thời: tsc --noEmit && eslint . && next build
```

### 5. Kiểm tra chuỗi dịch đa ngôn ngữ
```bash
npm run i18n-con-lai
# Quét toàn bộ mã nguồn tìm các chuỗi tiếng Việt cứng chưa gắn khóa i18n
```

---

## 🔒 Tài khoản Trải nghiệm Mặc định (Mock Accounts)

Khi chạy mock THAY CHO backend thật (`DOTNET_API_URL=http://localhost:5099`), đăng nhập được bằng các tài khoản mẫu dưới đây. Ở chế độ thường — backend thật cho `/lead`, mock cho phần còn lại — hãy đăng nhập bằng tài khoản thật; mock nhận diện người dùng qua hồ sơ do proxy gửi kèm.

| Email | Vai trò | Quyền hạn chính |
|---|---|---|
| `admin@vfl.vn` | **CEO / Admin** | Toàn quyền tất cả các cơ sở và báo cáo tài chính cấp cao |
| `manager.q7@vfl.vn` | **Quản lý CLB** | Quản lý nhân viên, duyệt hợp đồng, cấu hình sản phẩm tại cơ sở |
| `leader.sale@vfl.vn` | **Trưởng nhóm** | Xem báo cáo doanh thu, chia bài Lead, giám sát ca trực thu ngân |
| `staff.q7@vfl.vn` | **Tư vấn / Lễ tân** | Tiếp nhận & chăm sóc Lead, bán hàng tại quầy POS, lập báo giá |
| `coach.pt@vfl.vn` | **Huấn luyện viên** | Xem lịch tập, xếp lịch hẹn test InBody và dạy kèm hội viên |

*(Mật khẩu mặc định: bất kỳ hoặc xem hướng dẫn trong màn hình đăng nhập).*

---

## 📄 Bản quyền & Vận hành
Dự án được xây dựng cho hệ thống chuỗi phòng tập **VFL Fitness**. Mọi đóng góp và thay đổi mã nguồn cần tuân thủ quy chuẩn `npm run kiem-tra` trước khi tạo Pull Request.
