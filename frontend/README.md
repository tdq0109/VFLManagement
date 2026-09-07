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
- **Bộ lọc 2 tầng thông minh**:
  - Tìm kiếm theo Tên / SĐT / Email, lọc theo Giai đoạn, CLB, Nhân viên, Vùng, Khoảng ngày.
  - Dải chip **Lọc thông minh**: *Tất cả*, *Thiếu SĐT*, *Nguội >30 ngày*, *Chưa gán CLB*, *Chưa gán nhân viên*, *Trùng lặp*.
- **Bảng danh sách Lead**: Hỗ trợ xem mật độ cao, phân trang và chọn nhiều hàng loạt.
- **Panel Chi tiết Lead (Slide-over Overlay)**:
  - Bấm vào bất kỳ dòng nào sẽ trượt mở bảng chi tiết đè lên phần chính màn hình.
  - **Progressive Profile**: Đánh giá độ hoàn thiện hồ sơ (Cổng Báo giá, Cổng Dùng thử), nút *Tạo báo giá →*.
  - **Đổi giai đoạn**: Cập nhật trạng thái phễu và tự động ghi vào dòng thời gian.
  - **Ghi hoạt động**: Ghi nhận cuộc gọi, tin nhắn Zalo, gặp mặt quầy (chiều inbound / outbound).
  - **Việc cần làm**: Thêm và theo dõi các đầu việc nhắc nhở.
  - **Phụ trách (Owner)**: Phân bổ và đổi người phụ trách lead.
  - **Chuyển thành hội viên**: Chốt thành công (Won) và chuyển sang lập hồ sơ hội viên.

### 3. 👥 Hội viên (`/hoi-vien`)
- Danh sách hội viên phân trang, tìm kiếm debounce.
- Lọc theo trạng thái: *Đang hoạt động*, *Bảo lưu*, *Hết hạn*, *Đã huỷ*.
- Drawer xem chi tiết hồ sơ, gói tập đang kích hoạt, form chỉnh sửa và chuyển đổi trạng thái.

### 4. 👔 Nhân viên & Phân quyền (`/nhan-vien`)
- **Danh bạ**: Quản lý thông tin nhân viên, cơ sở làm việc, trạng thái hợp đồng lao động.
- **Ma trận phân quyền (RBAC Matrix)**: Bảng hiển thị trực quan các đặc quyền tương ứng với từng cấp bậc nhân sự.

### 5. 🏷️ Sản phẩm & Khuyến mãi (`/san-pham`)
- Quản lý danh mục gói tập (Gói hội viên, PT kèm riêng, Lớp Yoga/Pilates, Đồ uống/phụ kiện quầy).
- **Cơ chế Giá sàn (Price Floor)**: Thiết lập giá tối thiểu bắt buộc, chống nhân viên tự ý giảm giá phá giá sàn.
- **Khuyến mãi**: Cấu hình giảm giá theo % hoặc tiền mặt, tự động cảnh báo nếu vi phạm giá sàn.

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

### 2. Chạy máy chủ Backend giả lập (Mock .NET Server)
Hệ thống đi kèm một backend mock đầy đủ endpoint phục vụ quá trình phát triển Frontend:
```bash
npm run mock
# Server chạy tại http://localhost:5000 (hoặc cổng cấu hình trong .env.local)
```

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

Khi chạy ở chế độ `npm run mock`, bạn có thể đăng nhập bằng các tài khoản mẫu:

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
