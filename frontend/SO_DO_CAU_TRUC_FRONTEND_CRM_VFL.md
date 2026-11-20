# Sơ đồ cấu trúc Frontend — CRM-VFL (package `vfl-web`)

> Tổng hợp ngày 21/09/2026 từ mã nguồn `E:\VFL Alpha Management\CRM-VFL`.
> Mục đích: bức tranh toàn cảnh từng thư mục, từng file/component và vai trò của nó, để mang sang tài khoản/phiên làm việc khác.
> Đi cùng tài liệu: `SO_DO_CAU_TRUC_BACKEND_VLF_CRM.md`.

---

## 1. Tổng quan

| Hạng mục | Giá trị |
|---|---|
| Framework | Next.js 16.3 (App Router) + React 18 + TypeScript 5 |
| Giao diện | Tailwind CSS 3.4, Radix Dialog, lucide-react, `clsx` + `tailwind-merge` |
| Dữ liệu | TanStack Query v5 (cache, invalidate theo sự kiện nghiệp vụ) |
| Đa ngôn ngữ | Tự viết: `vi.json` / `en.json`, lưu lựa chọn bằng cookie |
| Backend | Spring Boot (`DOTNET_API_URL=http://localhost:8080/api/v1`) — tên biến còn giữ từ thời định dùng .NET |
| Giả lập | `tools/mock-dotnet.mjs` (cổng 5099) cho các màn backend chưa có API |
| Gói nội bộ | `src/packages/`: chữ ký tay, VietQR, xuất Excel (không dùng thư viện ngoài) |
| Lệnh | `npm run dev` (Next + mock), `dev:next`, `build`, `mock`, `kiem-tra` (tsc + eslint + build), `i18n-con-lai` |

### 1.1 Kiến trúc & luồng request

```mermaid
flowchart LR
  B[Trình duyệt<br/>Component + hook TanStack Query] -->|lib/api/client.ts<br/>fetch /api/*| N[Next.js server]
  N -->|/api/auth/*| AR[Route handler auth<br/>đặt/xoá cookie httpOnly]
  N -->|/api/[...path]| P[Proxy chung route.ts]
  P -->|manHinh.apiCoThat = true<br/>+ Bearer từ cookie| BE[(Spring Boot /api/v1)]
  P -->|chưa có API thật| M[(mock-dotnet.mjs :5099)]
  AR --> BE
  X[proxy.ts - edge] -.chặn trước khi render<br/>chưa đăng nhập → /dang-nhap.-> N
```

Nguyên tắc chính:
- Trình duyệt **không bao giờ** gọi thẳng backend, **không** cầm token: token nằm trong cookie httpOnly, proxy Next gắn `Authorization: Bearer`.
- `lib/api/client.ts` gặp 401 → gọi `/api/auth/refresh` **một lần dùng chung** cho mọi request đồng thời rồi thử lại.
- Mỗi màn = 1 thư mục `features/<màn>/` theo khuôn: `api.ts` (endpoint) → `hooks/` (query/mutation) → `components/` (UI) → `<Màn>Screen.tsx`; luật nghiệp vụ là **hàm thuần** trong file `.ts` riêng (không import React) để test và dùng lại.
- Phân quyền FE chỉ là ẩn/hiện; backend mới chặn thật. Thang vai trò: `ctv < staff = coach < leader < accountant < manager < director < ceo`.

### 1.2 Trạng thái nối API (theo `src/lib/manHinh.ts`)

| Màn (href) | Tiền tố API | Backend thật? |
|---|---|---|
| `/lead` | `/lead` | **Có** (đang chạy thật) |
| `/san-pham` | `/san-pham`, `/khuyen-mai`, `/voucher` | Backend **đã có** nhưng `MAN_CO_API` chưa bật → vẫn chạy mock |
| `/tong-quan`, `/hoi-vien`, `/nhan-vien`, `/dat-lich`, `/ban-hang/quay`, `/ban-hang/giam-sat-ca`, `/ban-hang/hop-dong` | tương ứng | Chưa — chạy mock, hiện dải "dữ liệu mẫu" |

---

## 2. Cây thư mục gốc

```
CRM-VFL/
├── package.json            # name "vfl-web", scripts, dependencies
├── next.config.mjs, tsconfig.json, tailwind.config.ts, postcss.config.mjs, eslint.config.mjs
├── .env.example / .env.local   # DOTNET_API_URL, MOCK_API_URL
├── README.md               # Giới thiệu module, cách chạy, tài khoản mock
├── tools/
│   ├── dev.mjs             # `npm run dev`: chạy Next + mock cùng lúc (một terminal)
│   ├── mock-dotnet.mjs     # Backend giả lập (~117KB) cho mọi nhóm API, có tài khoản mẫu
│   └── quet-chuoi-viet.mjs # Quét chuỗi tiếng Việt cứng chưa gắn khoá i18n
└── src/
    ├── proxy.ts            # "Middleware" Next 16 (edge): chặn/chuyển hướng theo cookie phiên
    ├── app/                # Định tuyến App Router: trang, layout, route handler API
    ├── components/         # Component dùng chung: auth, khung app (shell), UI nền
    ├── features/           # 9 nhóm màn nghiệp vụ
    ├── lib/                # Tầng hạ tầng: API client, auth, i18n, query, format, storage, server
    └── packages/           # Gói nội bộ tự viết: signature-pad, vietqr, xlsx-writer
```

---

## 3. `src/proxy.ts`
Chạy ở edge trước khi React render (Next 16 đổi `middleware.ts` → `proxy.ts`). Xét **cả** cookie access lẫn refresh: chưa đăng nhập → `/dang-nhap`; đã đăng nhập mà vào `/dang-nhap` → trang mặc định; `/` → `TRANG_MAC_DINH`. Chỉ để đỡ chớp màn hình, bảo mật thật ở backend.

---

## 4. `src/app/` — Định tuyến

```
app/
├── layout.tsx              # Layout gốc: <html lang>, font, metadata, bọc <Providers> với ngôn ngữ đọc từ cookie
├── providers.tsx           # (client) QueryClientProvider + NgonNguProvider
├── page.tsx                # "/" → redirect trang mặc định
├── globals.css             # Tailwind base + biến màu
├── dang-nhap/
│   ├── page.tsx            # Trang đăng nhập (ngoài khu app)
│   └── LoginForm.tsx       # Form email + mật khẩu → POST /api/auth/login
├── (app)/                  # Nhóm route KHU ĐÃ ĐĂNG NHẬP (không tạo segment URL)
│   ├── layout.tsx          # Đọc phiên ở server (getSessionUser); lỗi → /api/auth/thoat; bọc SessionProvider + LocationProvider + AppShell
│   ├── tong-quan/page.tsx  → TongQuanScreen
│   ├── lead/page.tsx       → LeadScreen
│   ├── hoi-vien/page.tsx   → HoiVienScreen
│   ├── nhan-vien/page.tsx  → NhanVienScreen
│   ├── san-pham/page.tsx   → SanPhamScreen
│   ├── dat-lich/page.tsx   → DatLichScreen
│   └── ban-hang/
│       ├── quay/page.tsx          → BanHangQuayScreen (POS bán vé ngày)
│       ├── giam-sat-ca/page.tsx   → GiamSatCaScreen
│       └── hop-dong/page.tsx      → HopDongScreen
└── api/                    # Route handler chạy trên server Next
    ├── [...path]/route.ts  # PROXY CHUNG GET/POST/PUT/PATCH/DELETE: chọn đích backend thật hay mock (theo manHinh.apiCoThat), gắn Bearer, lọc header hop-by-hop
    ├── auth/
    │   ├── login/route.ts   # POST → backend /auth/login, đặt cookie access + refresh
    │   ├── refresh/route.ts # POST → backend /auth/refresh, xoay cookie
    │   ├── me/route.ts      # GET hồ sơ người dùng hiện tại
    │   ├── logout/route.ts  # POST → backend /auth/logout, xoá cookie
    │   ├── lam-moi/route.ts # GET: làm mới phiên rồi quay lại trang cũ (dùng khi server component thấy token hết hạn)
    │   └── thoat/route.ts   # GET: xoá cookie rồi về /dang-nhap (server component không tự xoá cookie được)
    └── suc-khoe/route.ts    # GET health-check: kiểm backend/mock có sống
```

Mỗi `page.tsx` chỉ là vỏ mỏng: đặt metadata và render `<XxxScreen/>` từ `features/`.

---

## 5. `src/components/` — Dùng chung

### 5.1 `components/auth/`
| File | Vai trò |
|---|---|
| `SessionProvider.tsx` | Context hồ sơ người dùng (`useSession`), luôn khác null trong khu `(app)`. |
| `Can.tsx` | Ẩn/hiện con theo vai trò/năng lực (`<Can role="leader">`). |
| `LogoutButton.tsx` | Nút đăng xuất: gọi `/api/auth/logout`, dọn cache + kho theo người dùng. |

### 5.2 `components/shell/` — Khung ứng dụng
| File | Vai trò |
|---|---|
| `AppShell.tsx` | Khung chính: sidebar menu (lọc theo vai trò), Topbar, vùng nội dung, dải dữ liệu mẫu. |
| `Topbar.tsx` | Thanh trên: chọn CLB, đổi ngôn ngữ, tên người dùng, đăng xuất. |
| `navigation.ts` | Menu là dữ liệu: `NAV` (khoá i18n, href, `minRole`), `visibleNav(user)`, `TRANG_MAC_DINH`. |
| `LocationProvider.tsx` | Context CLB đang chọn (`useLocationScope`), hỗ trợ "tất cả CLB" cho người có `allLocations`. |
| `NgonNguProvider.tsx` | Context ngôn ngữ: `useNgonNgu`, `useT()` trả hàm `t(key, thamSo)` đã gắn ngôn ngữ. |
| `NutDoiNgonNgu.tsx` | Nút chuyển vi ↔ en. |
| `DaiDuLieuMau.tsx` | Dải cảnh báo "đang xem dữ liệu mẫu" trên màn chưa nối API (dựa `duLieuMau(pathname)`). |

### 5.3 `components/ui/` — Bộ component nền (màn chỉ import qua `index.ts`)
| File | Vai trò |
|---|---|
| `Button.tsx` | Nút với biến thể/kích cỡ/trạng thái loading. |
| `Card.tsx` | Khung thẻ. |
| `Table.tsx` | `Table`, `Th`, `Td` chuẩn hoá bảng. |
| `Pagination.tsx` | Phân trang (trang từ 1). |
| `Pill.tsx` | Nhãn trạng thái màu. |
| `Drawer.tsx` | Ngăn trượt bên phải (Radix Dialog). |
| `ConfirmDialog.tsx` | Hộp xác nhận hành động. |
| `FormField.tsx` | Nhãn + ô nhập + lỗi field. |
| `MoneyInput.tsx` | Ô nhập tiền VND (nhóm hàng nghìn, số nguyên). |
| `MultiSelect.tsx` | Ô chọn nhiều giá trị có tìm kiếm (`MucChon`). |
| `PageHeader.tsx` | Tiêu đề màn + vùng nút hành động. |
| `QueryState.tsx` | Hiển thị loading/lỗi/rỗng cho một query. |
| `Toast.tsx` | `toast()` + `<Toaster/>` thông báo nổi. |
| `ErrorBoundary.tsx` | Bắt lỗi render, hiện màn lỗi thay vì trắng trang. |

---

## 6. `src/lib/` — Hạ tầng

### 6.1 `lib/api/` — Máy khách HTTP phía trình duyệt
| File | Vai trò |
|---|---|
| `client.ts` | `api.get/post/put/patch/delete` gọi `/api/*`; tự refresh 1 lần khi 401 (dùng chung cho request đồng thời). |
| `errors.ts` | `ApiError` đọc ProblemDetails (`title`, `status`, `errors`) → `fieldErrors` để gắn vào ô nhập. |
| `types.ts` | Kiểu chung: `Vnd`, `IsoDate`, `Location`, `TaiKhoanNhanTien`, `PageQuery`, `Paged<T>`. |
| `index.ts` | Cửa công khai. |

### 6.2 `lib/auth/`
| File | Vai trò |
|---|---|
| `types.ts` | `UserProfile` (fullName, email, role, locations, allLocations), `DotnetAuthResponse`. |
| `permissions.ts` | Thang vai trò (`ROLE_RANK`, `ROLE_ORDER`), nhãn i18n, `hasMinRole`, `canManageRole`, `canActInLocation`, `canGrantAllLocations`, `assignableRoles`, `canManageStaff`. |
| `capabilities.ts` | Bảng năng lực (quyền chi tiết theo nhóm, cấp tối thiểu) dùng cho ma trận phân quyền. |
| `session.ts` | (server-only) Đặt/xoá/đọc cookie access & refresh. |
| `server.ts` | `getSessionUser()` gọi `/auth/me` ở server. |
| `cookies.ts` | Tên cookie phiên (dùng chung edge + server). |
| `paths.ts` | `internalPath()` chỉ nhận đường dẫn nội bộ — chống open-redirect. |

### 6.3 `lib/server/` — Chỉ chạy trên server Next
| File | Vai trò |
|---|---|
| `dotnet.ts` | `dotnet()` / `dotnetJson()` gọi thô backend (`no-store`). |
| `mockDotnet.ts` | Gọi sang mock kèm hồ sơ người dùng thật (nhớ theo token, TTL ngắn), báo lỗi khi mock chưa chạy. |
| `http.ts` | `relay()` chuyển tiếp response backend về trình duyệt. |

### 6.4 `lib/query/` — TanStack Query
| File | Vai trò |
|---|---|
| `queryClient.ts` | Tạo QueryClient (staleTime, retry). |
| `keys.ts` | Toàn bộ query key theo màn + `AFFECTED_BY` (sự kiện nghiệp vụ → nhánh key cần invalidate) + `invalidateAffected`. |
| `baoLoi.ts` | `useBaoLoiGhi()` — toast lỗi đã dịch, gắn vào `onError` mọi mutation. |
| `motLuot.ts` | `useMotLuot()` — chặn bấm đúp (mutation chạy một lượt). |
| `donPhien.ts` | Dọn cache + kho khi đăng xuất / khi vào trang đăng nhập. |

### 6.5 `lib/i18n/`
| File | Vai trò |
|---|---|
| `index.ts` | `t(locale, key, thamSo)`, `LOCALES`, `DEFAULT_LOCALE`, kiểu `LyDo` (lý do chặn dạng khoá). |
| `vi.json` / `en.json` | Từ điển (~60KB / 55KB). |
| `tu-dien-he-cu.json` | Từ điển hệ cũ (đối chiếu). |
| `ngonNgu.ts` | Đọc/lưu ngôn ngữ phía client (cookie). |
| `ngonNguServer.ts` | Đọc ngôn ngữ ở server, `tTrenServer`. |
| `cookieNgonNgu.ts` | Tên cookie, thời hạn, dựng chuỗi Set-Cookie. |

### 6.6 `lib/format/`, `lib/hooks/`, `lib/storage/`, file lẻ
| File | Vai trò |
|---|---|
| `format/date.ts` | Ngày giờ theo giờ địa phương (tránh `toISOString` lệch UTC+7): `toIsoDate`, `fmtDate`, `mondayOf`, `monthBounds`… |
| `format/money.ts` | Định dạng/parse tiền VND số nguyên. |
| `format/text.ts` | `normalize` (bỏ dấu để tìm), `initials`, `maskPhone`. |
| `hooks/useDebouncedValue.ts` | Trễ giá trị ô tìm kiếm. |
| `hooks/useTrangThaiUrl.ts` | Trang, số dòng, bộ lọc, sắp xếp trên URL; tự về trang 1 khi đổi CLB/bộ lọc (`useOTimUrl` cho ô tìm). |
| `storage/clbDangChon.ts` | Kho CLB đang chọn (sessionStorage, dùng `useSyncExternalStore`). |
| `storage/quenPhien.ts` | Xoá mọi kho theo người dùng khi đăng xuất (mỗi kho một try). |
| `manHinh.ts` | **Công tắc màn thật/mock**: `MAN_CO_API`, `NHOM` (màn ↔ tiền tố API), `manDaNoiApi`, `duLieuMau`, `apiCoThat`, `manMacDinh`. Thêm API cho màn nào → thêm href vào `MAN_CO_API`. |
| `locations.ts` | `taiKhoanNhanTienCua(locationId)` — tài khoản nhận chuyển khoản của từng CLB (cho VietQR). |
| `utils.ts` | `cn()` gộp className. |

---

## 7. `src/packages/` — Gói nội bộ tự viết

| Gói / file | Vai trò |
|---|---|
| **signature-pad** | Chữ ký tay trên hợp đồng. |
| `chu-ky.ts` | Hàm thuần: khung vẽ theo DPR, đếm nét, xoá nền trắng ảnh tải lên, kiểm kích thước. |
| `ChuKyPad.tsx` | Component canvas ký (handle: xoá, lấy dữ liệu, nạp ảnh). |
| **vietqr** | Mã QR chuyển khoản chuẩn NAPAS. |
| `vietqr.ts` | Dựng chuỗi VietQR (TLV, CRC16), danh sách ngân hàng, chuẩn hoá nội dung/số TK. |
| `ma-tran.ts` | Ma trận QR (qua `qrcode-generator`, mức sửa lỗi M). |
| `MaQR.tsx` | Vẽ QR SVG. |
| `KhoiChuyenKhoan.tsx` | Khối "chuyển khoản": QR + ngân hàng + STK + số tiền + nội dung. |
| **xlsx-writer** | Xuất Excel không cần thư viện. |
| `xlsx.ts` | Dựng workbook/sheet XML từ bảng. |
| `zip.ts` | Đóng gói ZIP (STORE) + CRC32. |
| `mau-xml.ts` | Style/theme XML cố định khớp mẫu kế toán. |
| `taiVe.ts` | Tải tệp `.xlsx` về máy. |

---

## 8. `src/features/` — 9 nhóm màn nghiệp vụ

Khuôn chung mỗi nhóm:

```
features/<nhóm>/
├── index.ts            # Cửa công khai (export Screen + thứ màn khác được dùng)
├── types.ts            # Kiểu dữ liệu + hằng (khoá i18n, thứ tự hiển thị)
├── api.ts              # NƠI DUY NHẤT biết endpoint của nhóm
├── <luật>.ts           # Hàm thuần nghiệp vụ (không React)
├── hooks/              # useXxx (query) + useXxxMutations (ghi, invalidate theo keys.ts)
├── components/         # UI con
└── <Nhóm>Screen.tsx    # Màn ghép toàn bộ
```

### 8.1 `features/lead/` — Khách tiềm năng ★ (đang chạy API thật)

**Endpoint (`api.ts` → `leadApi`)** — 22 lời gọi, khớp 1-1 `LeadFlowController` backend:
`GET /lead`, `/lead/pheu`, `/lead/danh-muc`, `/lead/tim-khach`, `/lead/{id}`, `/lead/{id}/hop-dong-cho-chot`, `/lead/san-pham-ban-duoc`; `POST /lead`, `PUT /lead/{id}/ho-so`, `POST /lead/giao-sale`, `/lead/{id}/hoat-dong`, `/lead/{id}/lich-hen`, `/lead/{id}/lich-hen/{lichHenId}/ket-qua`, `/lead/{id}/den-clb`, `/lead/{id}/tap-thu`, `/lead/{id}/tap-thu/{tapThuId}/ket-qua`, `/lead/{id}/hop-dong`, `/lead/{id}/hop-dong/{hopDongId}/thu-tien`, `/lead/{id}/chot`, `/lead/{id}/dong`, `/lead/{id}/do-mbs`, `/lead/{id}/co-hoi-moi`.

| File | Vai trò |
|---|---|
| `LeadScreen.tsx` | Màn chính: chỉ số, thanh bước (sub-nav/phễu), bộ lọc, bảng/kanban, ngăn chi tiết, ngăn thêm lead, modal chia bài. |
| `types.ts` | `LeadStage` (8 giá trị = `ck_leads_stage`), `LeadTomTat`, `LeadChiTiet`, `LichHen`, `LuotDen`, `BuoiTapThu`, `HopDongRutGon`, `SuKienLead`, `PheuLead`, bộ lọc, input các lệnh ghi. |
| `flow.ts` | Luật Lead Flow (bản FE của `LeadFlow.java`): `STAGES`, `BUOC_FLOW`, `chuyenDuoc`, `kiemTraLech`, `quaHanChamSoc`, `coHenHomNay`, `LOC_NHANH`, chuẩn hoá/kiểm SĐT. |
| `viecKeTiep.ts` | Câu "việc kế tiếp" của một lead theo stage + mốc thời gian. |
| `thoiGian.ts` | Hiển thị mốc lịch ("Hôm nay 18:00", "Mai 09:30"), quá hạn, chuyển ô datetime. |
| `mockApi.ts`, `mockData.ts` | Bộ giả lập cũ — **không còn được import** (giữ làm tham chiếu thông điệp lỗi). |
| `hooks/useLead.ts` | `useLeadList`, `usePheuLead`, `useDanhMucLead`, `useLeadDetail`, `useSanPhamBanDuoc`, `useHopDongChoChot`, `useTimKhach`. |
| `hooks/useLeadMutations.ts` | 15 mutation: `useTaoLead`, `useCapNhatHoSo`, `useGiaoSale`, `useGhiHoatDong`, `useDatLichHen`, `useCapNhatLichHen`, `useGhiNhanDen`, `useDatTapThu`, `useKetQuaTapThu`, `useLapHopDong`, `useThuTienHopDong`, `useChotDangKy`, `useDongLead`, `useDoVeMbs`, `useMoCoHoiMoi`. |
| `components/LeadSubNav.tsx` | Thanh các bước phễu có số đếm. |
| `components/ChiSoLeadCards.tsx` | Thẻ chỉ số tổng. |
| `components/LeadFilterBar.tsx` → `LeadFilters.tsx` | Thanh tìm kiếm + lọc nhanh; ba ô chọn nguồn/sale/dịch vụ. |
| `components/LeadMasterTable.tsx` | Chọn kiểu xem → `LeadTable.tsx` (bảng) hoặc `KanbanBoard.tsx` (cột theo stage, thẻ `LeadCard.tsx`). |
| `components/NhanLead.tsx` | Mảnh hiển thị dùng lại: `StagePill`, `NguonBadge`, `LienHe`, `SaleTen`, `AnhDaiDien`, `ViecKeTiepText`, `TienTrinhMini`, `useBayGio`. |
| `components/ThemLeadDrawer.tsx` | Ngăn thêm lead: nhập khách, tra trùng (`tim-khach`), nguồn, dịch vụ. |
| `components/ChiaBaiModal.tsx` | "Chia bài": giao một/nhiều lead cho sale. |
| `components/LeadDetailDrawer.tsx` | Ngăn chi tiết lead: đầu trang + cột trái (hồ sơ, dòng thời gian) + cột phải `LeadDetailSidePanel.tsx` (bước tiếp theo, nút chính/phụ theo stage). |
| `components/chi-tiet/HoSoKhach.tsx` | Hồ sơ khách + sửa hồ sơ. |
| `components/chi-tiet/TienTrinhLead.tsx` | Tiến trình 8 bước (lần gần nhất vào mỗi bước, bước chưa tới). |
| `components/chi-tiet/DongThoiGian.tsx` | Dòng thời gian sự kiện + ô ghi chú/hoạt động. |
| `components/chi-tiet/HanhDong.tsx` | (~37KB) Các form chuyển bước: `LichHenForm`, `CapNhatHenForm`, `DenClbForm`, `TapThuForm`, `KetQuaTapThuForm`, `ChotForm` (chọn/lập hợp đồng, thu tiền: tiền mặt/chuyển khoản/thẻ), `DongLeadForm`. |

### 8.2 `features/san-pham/` — Sản phẩm, Bảng giá, Khuyến mãi (backend có, FE chưa bật)

**Endpoint:** `GET /san-pham`, `/san-pham/tong-quan`, `/san-pham/thong-ke` *(backend chưa có)*, `/san-pham/{id}`; `POST /san-pham`; `PUT /san-pham/{id}`; `PATCH /san-pham/{id}/gia-san`, `/san-pham/{id}/trang-thai`; `GET/POST /khuyen-mai`, `PUT /khuyen-mai/{id}`, `PATCH /khuyen-mai/{id}/kich-hoat`.

| File | Vai trò |
|---|---|
| `SanPhamScreen.tsx` | Màn có tab: Danh mục / Bảng giá / Khuyến mãi / Voucher; xuất Excel. |
| `types.ts` | `LoaiSanPham`, `LoaiHinhTap`, `NhomPt`, `SanPham`, `CanhBaoSanPham`, `TongQuanSanPham`, `KhuyenMai`, input, hằng thứ tự/khoá i18n. |
| `gia.ts` | Luật giá thuần: kiểm giá sàn, giá sau giảm, thuế/giá gồm VAT, đơn giá/buổi, giá/người, mức thấp nhất được bán, biên giá, khuyến mãi đang chạy, dựng dòng bảng giá, **4 cảnh báo** (khớp `SanPhamFlow.java`). |
| `xuatExcel.ts` | `xuatDanhMucXlsx` qua `packages/xlsx-writer`. |
| `hooks/useSanPham.ts` | `useSanPhamList`, `useSanPhamDetail`, `useTongQuanSanPham`, `useKhuyenMaiList`. |
| `hooks/useSanPhamMutations.ts` | Tạo/sửa sản phẩm, đặt giá sàn, đổi trạng thái, tạo/sửa/bật-tắt khuyến mãi. |
| `components/SanPhamSubNav.tsx` | Thẻ theo loại sản phẩm (có vạch màu, dấu tích lọc). |
| `components/SanPhamToolbar.tsx` | Tìm, lọc CLB/trạng thái/cảnh báo, sắp xếp, kiểu xem. |
| `components/CanhBaoSanPhamCards.tsx` | Thẻ đếm 4 loại cảnh báo. |
| `components/SanPhamDanhSach.tsx` | Chọn kiểu xem → `SanPhamTable.tsx` (bảng) / `SanPhamGrid.tsx` (lưới thẻ, thanh dư địa giá). |
| `components/NhanSanPham.tsx` | Mảnh hiển thị: quy cách gói, nhóm con, phạm vi CLB, pill cảnh báo, giá hai dòng, giá tốt nhất. |
| `components/SanPhamDetail.tsx` | Chi tiết sản phẩm. |
| `components/SanPhamForm.tsx` | Form tạo/sửa (đổi trường giá → backend sinh version mới). |
| `components/GiaSanPanel.tsx` | Đặt ngưỡng bán thấp nhất (giá sàn). |
| `components/BangGiaTab.tsx` | Bảng giá: giá khách trả theo từng chương trình khuyến mãi, xuất Excel. |
| `components/KhuyenMaiTable.tsx` / `KhuyenMaiForm.tsx` | Danh sách / form khuyến mãi. |
| `components/SanPhamFilters.tsx` | Bộ lọc cũ — **không còn được import**. |

### 8.3 `features/voucher/` — Voucher (tab trong màn Sản phẩm)

**Endpoint:** `GET/POST /voucher/dot`, `PUT /voucher/dot/{id}`, `PATCH /voucher/dot/{id}/kich-hoat`, `POST /voucher/dot/{id}/phat-hanh`, `GET /voucher`, `POST /voucher/{id}/thu-hoi`, `POST /voucher/kiem-ma`, `POST /voucher/su-dung`.

| File | Vai trò |
|---|---|
| `types.ts` | `DotVoucher`, `MaVoucher`, `KetQuaKiemMa`, loại đợt, loại ưu đãi (3 kiểu loại trừ nhau), trạng thái. |
| `hooks.ts` | `useDotVoucher`, `useMaVoucher`, tạo/sửa/bật-tắt đợt, phát hành, thu hồi, `useKiemMa` (không cache), `useSuDungVoucher`. |
| `components/VoucherTab.tsx` | Tab chính: danh sách đợt, danh sách mã. |
| `components/DotVoucherForm.tsx` | Form đợt voucher. |
| `components/KiemMaBox.tsx` | Ô kiểm mã — thiết kế để màn Hợp đồng và POS dùng lại. |

### 8.4 `features/tong-quan/` — Tổng quan (mock)
**Endpoint:** `GET /tong-quan/tom-tat`, `/tong-quan/doanh-thu`, `/tong-quan/top-san-pham`, `/tong-quan/hom-nay`.

| File | Vai trò |
|---|---|
| `TongQuanScreen.tsx` | Dashboard: chọn kỳ, thẻ chỉ số (so kỳ trước), biểu đồ doanh thu, top sản phẩm, hôm nay. |
| `tong-quan.ts` | Hàm thuần: số ngày kỳ, kỳ trước, % thay đổi, chuỗi ngày đủ, thang cột biểu đồ. |
| `types.ts` | `MaKy`, `Ky`, `TomTatTongQuan`, `DiemDoanhThu`, `TopSanPham`, `HomNay`. |
| `hooks/useTongQuan.ts` | `useTomTat`, `useTomTatKyTruoc`, `useDoanhThuTheoNgay`, `useTopSanPham`, `useHomNay`. |
| `components/` | `ChonKy` (chọn kỳ), `ChiSoCard`, `BieuDoCot` (biểu đồ cột tự vẽ), `BangTop`, `HomNayPanel`. |

### 8.5 `features/hoi-vien/` — Hội viên (mock)
**Endpoint:** `GET/POST /hoi-vien`, `GET/PUT /hoi-vien/{id}`, `PATCH /hoi-vien/{id}/trang-thai`.

| File | Vai trò |
|---|---|
| `HoiVienScreen.tsx` | Danh sách + lọc + chi tiết + form. |
| `types.ts` | `HoiVien`, `HoiVienStatus`, `GioiTinh`, params, input. |
| `hooks/` | `useHoiVienList`, `useHoiVienDetail`, `useHoiVienMutations` (tạo/sửa/đổi trạng thái). |
| `components/` | `HoiVienTable`, `HoiVienFilters`, `HoiVienDetail`, `HoiVienForm`, `TrangThaiPill`. |

### 8.6 `features/nhan-vien/` — Nhân viên & phân quyền (mock, từ cấp leader)
**Endpoint:** `GET/POST /nhan-vien`, `GET/PUT /nhan-vien/{id}`, `PATCH /nhan-vien/{id}/vai-tro`, `PATCH /nhan-vien/{id}/trang-thai`.

| File | Vai trò |
|---|---|
| `NhanVienScreen.tsx` | Danh sách nhân viên + tab ma trận phân quyền. |
| `types.ts` | `NhanVien` (vai trò, CLB, cờ toàn hệ thống), input, `DoiVaiTroInput`. |
| `hooks/` | `useNhanVienList`, `useNhanVienDetail`, `useNhanVienMutations` (tạo/sửa/đổi vai trò/đổi trạng thái). |
| `components/` | `NhanVienTable`, `NhanVienFilters`, `NhanVienDetail`, `NhanVienForm`, `VaiTroPanel` (đổi vai trò theo quyền người gán), `MaTranPhanQuyen` (bảng năng lực × vai trò từ `capabilities.ts`), `TrangThaiPill`. |

### 8.7 `features/dat-lich/` — Đặt lịch buổi tập (mock)
**Endpoint:** `GET /dat-lich/tuan`, `/dat-lich/hlv/{hlvId}`, `/dat-lich/huan-luyen-vien`, `/dat-lich/buoi/{id}`; `POST/PUT /dat-lich/buoi`, `PATCH .../huy`; giữ chỗ `POST .../giu-cho`, chốt `POST .../cho/{choId}/chot`, bỏ `DELETE .../cho/{choId}`; hàng chờ `POST/DELETE .../hang-cho`.

| File | Vai trò |
|---|---|
| `DatLichScreen.tsx` | Lịch tuần, chi tiết buổi, form buổi. |
| `lich.ts` | Hàm thuần: chồng lấn khung giờ, trùng lịch HLV, chỗ còn lại, sức chứa, lý do không đặt được, gom theo ngày. |
| `types.ts` | `Buoi`, `LoaiBuoi`, `ChoDat`, `ChoDoi`, `HuanLuyenVien`, input. |
| `hooks/` | `useLichTuan`, `useBuoiDetail`, `useDanhSachHlv`, `useLichHlv`; mutation tạo/sửa/huỷ buổi, giữ/chốt/bỏ chỗ, vào/rời hàng chờ. |
| `components/` | `TuanNav`, `LichTuan`, `BuoiCard`, `BuoiDetail`, `BuoiForm`. |

### 8.8 `features/ban-hang-quay/` — POS bán vé ngày + Giám sát ca (mock)
**Endpoint:** `GET /ban-hang-quay/ca-dang-mo`, `/hang`, `/ca`, `/ca/{caId}`, `/ngay`; `POST /ca` (mở), `/ca/{caId}/dong`, `/ca/{caId}/giao-dich`, `/ca/{caId}/chuyen-ca`, `/chot-ngay`; `PATCH /ca/{caId}/giao-dich/{id}/huy`.

| File | Vai trò |
|---|---|
| `BanHangQuayScreen.tsx` | Màn thu ngân: mở ca, bán hàng (giỏ), lịch sử giao dịch, đóng/chuyển ca, chốt ngày. |
| `GiamSatCaScreen.tsx` | Màn quản lý (từ leader): lọc ca, tổng hợp, đối soát, chuỗi ca trong ngày. |
| `types.ts` | `CaThuNgan`, `GiaoDich`, `PhuongThuc` (chỉ tiền mặt vào két), `ChotNgay`, input. |
| `quay.ts` | Luật POS: thành tiền, tổng giỏ, doanh thu theo phương thức, tiền mặt kỳ vọng, chênh lệch, lý do không bán/không đóng ca. |
| `khungCa.ts` | Khung ca (2 ca/3 ca, ca qua đêm), ngày làm việc, giờ vượt khung, tiền cuối ngày kỳ vọng, lệch bàn giao. |
| `chuyenCa.ts` | Mở ca muộn, ca kế tiếp, lý do không chuyển ca/không chốt ngày, tổng kết ngày. |
| `giamSat.ts` | Mức lệch, ca mở quá lâu, số huỷ đáng ngờ, đối soát từng ca/chuỗi, tổng hợp giám sát. |
| `hooks/` | `useCaDangMo`, `useHangQuay`, `useDanhSachCa`, `useNgayLamViec`; mutation mở/đóng ca, bán, huỷ giao dịch, chuyển ca, chốt ngày. |
| `components/` | `MoCaForm`, `BangHang`, `GioHang`, `LichSuGiaoDich`, `ChotNgayPanel`, `BangCa`, `BoLocGiamSatCa`, `TongHopGiamSatCards`, `ChiTietCa`, `DoiSoatCa`, `ChuoiCaNgay`, `SoGiaoDichBang`, `ChuYPill`. |

### 8.9 `features/hop-dong/` — Hợp đồng (mock, từ staff)
**Endpoint:** `GET/POST /hop-dong`, `GET/PUT /hop-dong/{id}`, `POST /hop-dong/{id}/chuyen-trang-thai`, `POST /hop-dong/{id}/thanh-toan`.

| File | Vai trò |
|---|---|
| `HopDongScreen.tsx` | Danh sách, lọc, chi tiết, tạo/sửa, ký, thu tiền. |
| `types.ts` | Máy trạng thái hợp đồng (`TrangThaiHopDong`), `HopDong`, dòng sản phẩm, khuyến mãi áp dụng, thanh toán, chữ ký, mốc. |
| `hop-dong.ts` | Luật thuần: bảng chuyển tiếp + quyền chuyển, bước hợp đồng, tổng tiền, đã thu/còn phải thu, vi phạm giá sàn, lý do không chuyển/không thu. |
| `lyDo.ts` | Dịch lý do chặn (tham số là khoá i18n lồng). |
| `hooks/` | `useHopDongList`, `useHopDongDetail`; `useCreateHopDong`, `useUpdateHopDong`, `useChuyenTrangThai` (một hook cho mọi bước), `useThanhToanHopDong`; `useNguonChon` (tìm hội viên, sản phẩm bán được, khuyến mãi đang chạy). |
| `components/` | `HopDongTable`, `HopDongFilters`, `HopDongDetail`, `HopDongForm`, `DongSanPham`, `BangTongTien`, `StepHopDong` (thanh bước), `KyHopDongForm` (dùng `signature-pad`), `ThuTienForm` (dùng `vietqr`), `TrangThaiPill`. |

---

## 9. Bản đồ FE ↔ BE

| Màn FE | API FE gọi | Controller BE | Tình trạng |
|---|---|---|---|
| Đăng nhập | `/auth/login, refresh, logout, me` | `AuthController` | Khớp, chạy thật |
| Lead | `/lead/*` (22) | `LeadFlowController` | Khớp, chạy thật |
| Sản phẩm | `/san-pham/*`, `/khuyen-mai/*` | `SanPhamController`, `KhuyenMaiController` | BE có; FE chưa bật trong `MAN_CO_API`; thiếu `GET /san-pham/thong-ke` |
| Voucher | `/voucher/*` | `VoucherController` | BE có; FE chưa bật |
| Hội viên | `/hoi-vien/*` | (chỉ có `/customers`, `/memberships` gốc) | Chưa có |
| Nhân viên | `/nhan-vien/*` | (chỉ có `/employees` gốc) | Chưa có |
| Hợp đồng | `/hop-dong/*` | (chỉ có `/orders`, `/payments` gốc) | Chưa có |
| Đặt lịch | `/dat-lich/*` | — (mới có entity booking) | Chưa có |
| POS / Giám sát ca | `/ban-hang-quay/*` | — | Chưa có |
| Tổng quan | `/tong-quan/*` | — | Chưa có |

## 10. Ghi chú
- Tên biến `DOTNET_API_URL`, `lib/server/dotnet.ts`, `mockDotnet` là di sản khi dự định backend .NET; hiện trỏ tới Spring Boot.
- `package-lock.json` lệch `package.json` → dùng `npm install` thay vì `npm ci`.
- File mồ côi (không được import): `features/lead/mockApi.ts`, `features/lead/mockData.ts`, `features/san-pham/components/SanPhamFilters.tsx`.
- Bật màn Sản phẩm/Voucher dùng API thật: thêm `'/san-pham'` vào `MAN_CO_API` trong `src/lib/manHinh.ts` (proxy, dải nhắc, trang mặc định tự đổi theo).
