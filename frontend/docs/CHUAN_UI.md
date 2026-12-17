# Chuẩn giao diện CRM VFL

Chuẩn chung cho mọi màn của `frontend/`. Màn mới làm theo đúng chuẩn này; màn cũ được đưa về chuẩn theo kế hoạch các đợt (Đợt 1–9, xem `Danh_gia_UI_UX_toan_bo_va_ke_hoach_sua_2026-11-17.md`).
Bản rút gọn để kiểm khi code nằm ở `frontend/CLAUDE.md`.

Ký hiệu: **(Đợt N)** = phần đó do component / hook của đợt N cung cấp, chưa có thì làm theo dòng "Tạm thời".

---

## 1. Thiết bị mục tiêu

| | Quy định |
|---|---|
| Thiết bị | Máy tính ≥1280px, **tablet ngang 1024px** (iPad ở quầy lễ tân) và **điện thoại dọc 375–767px** (sale, PT, lễ tân cầm máy) |
| Mốc | `xl` = 1280px: dưới `xl` là chế độ tablet. `md` = 768px: dưới `md` là chế độ **điện thoại** (thanh đáy, bảng dạng thẻ, sheet đáy). `sm` (640px) chỉ dùng cho lưới form 1→2 cột và khung Drawer / HopThoai |
| Tablet | Nút cao ≥40px, ô nhập chữ 16px (Safari không tự phóng to), khoảng cách giữa hai nút bấm được ≥8px (`gap-2`) |
| Viết class | Cỡ máy tính là cỡ gốc, chỉ nâng ở tablet bằng `max-xl:` (vd. `h-8 max-xl:h-10`), chỉnh riêng cho điện thoại bằng `max-md:` (vd. `max-md:hidden`, `max-md:text-lg`). Không viết `h-10 xl:h-8`: `className` truyền vào sẽ thua `xl:` ở máy tính. Không đổi sang kiểu mobile-first — giữ một chiều viết cho cả dự án |
| Điện thoại | Kế thừa mọi quy định tablet (nút ≥40px, ô nhập 16px). Lề trang 16px (AppShell tự thu `p-6` của màn về `p-4`). Thứ cố định ở đáy (thanh đáy, chân sheet, toast) chừa `env(safe-area-inset-bottom)` — `viewportFit: 'cover'` đã đặt ở `app/layout.tsx`. Chiều cao theo màn dùng `dvh`, không `vh`. Không lồng vùng cuộn dọc trong trang: cả trang cuộn |
| Kiểm | Mở màn ở 1024px và **375px**: không cuộn ngang **cả trang** (bảng cuộn ngang trong khung được), lưới form 2 cột tự về 1 cột khi hẹp; ở 375px nội dung cuối không bị thanh đáy che |

## 2. Màu và chữ

| | Quy định |
|---|---|
| Màu | Chỉ dùng token trong `tailwind.config.ts` (`brand`, `ink`, `muted`, `line`, `ok`, `warn`, `bad`, `pill-*`…). Không mã màu thô (`#…`), không bảng màu Tailwind (`red-700`, `slate-500`) trong component. Ngoại lệ: canvas (chữ ký, QR, khung camera) |
| Viền | `line` (1,26:1) để kẻ bảng, chia khối. `line-strong` (3,13:1) cho viền **ô nhập** — `.field` đã dùng sẵn |
| Cỡ chữ | Nền 15px. Chữ đọc được (bảng, ghi chú, gợi ý, lỗi) tối thiểu `text-xs` (12px). `text-2xs` (11px) **chỉ** cho nhãn pill / badge. Cấm `text-[10px]`, `text-[11px]` — ngoại lệ: trang **in** (biên nhận `/bien-nhan/…`) giữ cỡ riêng cho vừa khổ giấy |
| Số | Cột số, tiền, giờ: `tabular-nums` (`Td align="right"` tự bật) |
| Màu mang nghĩa | Không chỉ dùng màu để báo trạng thái: kèm chữ hoặc icon (▲▼, "Quá hạn") |
| Icon | `lucide-react`. Không dùng emoji làm icon. Icon đứng cạnh chữ: `aria-hidden` |

## 3. Nút và điều khiển

| Trường hợp | Dùng | Ghi chú |
|---|---|---|
| Mọi nút | `<Button>` | Không tự style `<button>`. Cần kiểu mới thì thêm biến thể vào `Button.tsx` |
| Thẻ bấm được nhiều dòng (ô phễu, thẻ chỉ số, thẻ kanban, tab dạng thẻ, ô tên khách 2 dòng trong bảng, dòng chọn trong danh sách gợi ý / kết quả tìm, ô ca / buổi trong lịch, ảnh chọn được, ô icon + nhãn của thanh đáy điện thoại) | `<button type="button">` tự dựng — **ngoại lệ** | Bắt buộc: có trạng thái (`aria-pressed` / `role="tab"` + `aria-selected`) nếu là lựa chọn, giữ viền focus, chữ ≥ `text-xs` (`text-2xs` trong ô lịch). Nút một dòng thì vẫn dùng `Button`. Ngoại lệ nhỏ khác: nút ✕ nằm trong chip, nút nhóm của cây menu (`AppShell`) |
| Nút chính của màn / form | `variant="primary"` | Mỗi vùng **một** nút primary |
| Nút phụ | `variant="ghost"` hoặc `"subtle"` | |
| Xoá, huỷ, ngừng | `variant="danger"` | Luôn qua `ConfirmDialog` (mục 6) |
| Chữ dạng liên kết (Xem tất cả, Bỏ lọc) | `variant="link"` | |
| Nút chỉ có icon | `size="icon"` + `aria-label` | TypeScript bắt buộc `aria-label`; nhãn tự hiện khi rê chuột |
| Chọn một trong ≤5 giá trị ngắn (Tất cả / Sale / PT) | `<NhomChon>` | Không ghép tay cụm `<button aria-pressed>` |
| Chip: gợi ý chọn nhanh (+1 ngày, + Ngày sinh), bật/tắt trong nhóm chọn nhiều hoặc danh sách dài xuống dòng (lý do, chuyên sâu, kết quả gọi) | `<Chip>` (`chon` → `aria-pressed`, `tone="bad"` cho cảnh báo) | Chọn một trong ≤5 giá trị ngắn trên một hàng thì dùng `NhomChon` |
| Các phần của một màn / hồ sơ (Hồ sơ · Gói, Tại quầy · Đăng ký mặt · Nhật ký) | `<ThanhTab>` | Có sẵn `role="tablist"` / `role="tab"` / `aria-selected`. Tab cấp màn đưa lên URL (`?tab=`) |
| Mục con bên trong một tab (Bảng lương: BHXH · Lương cơ bản…, Nghỉ & OFF: Chờ duyệt · Đơn nghỉ…) | `<ThanhTab kieu="khoi">` | Dạng khối nền xám để hai tầng tab không trông như một; số đếm qua `dem` |
| Chọn một, ≤15 lựa chọn | `<select className="field">` | |
| Chọn một, >15 lựa chọn hoặc danh sách người (nhân viên, sale, khách) | `<ChonMot>` | Gõ không dấu để lọc, ↓/↑ + Enter chọn, `coTheXoa` để bỏ chọn |
| Chọn nhiều | `MultiSelect` / `ChonNhieuThe` | |
| Tiền | `MoneyInput` | |
| Ngày / giờ / tháng | `NgayInput`, `NgayGioInput`, `ThangInput`, `GioInput` | Không dùng `<input type="date">` trần |

## 4. Form

| | Quy định |
|---|---|
| Ô nhập | Mọi ô bọc `FormField` (nhãn hiển thị, `*` nếu bắt buộc, gợi ý, lỗi). Ô không thể có nhãn hiển thị thì `aria-label`. **Không** dùng placeholder thay nhãn |
| Lỗi | Lỗi từ API: `error={loi?.fieldError('tenTruong')}` (BE trả ProblemDetails `errors`). Lỗi ở ngay dưới ô, không chỉ báo toast |
| Bàn phím | **Enter sang ô kế**; ở ô cuối Enter **nhảy tới nút Lưu, không tự lưu**; Enter tại nút Lưu hoặc **Ctrl+Enter** mới lưu; Shift+Enter lùi một ô; textarea Enter xuống dòng. Bộ gõ đang ghép chữ thì không chuyển ô. Dùng `useEnterChuyenO(formRef)` (`lib/hooks`), không tự viết lại. Nút Lưu ở chân Drawer: `type="submit" form="<id form>"` (hoặc `data-nut-luu`) để Enter ở ô cuối tìm được |
| Bàn phím ảo | Ô số điện thoại `type="tel"`, ô số / mã `inputMode="numeric"`, email `type="email"` để điện thoại mở đúng bàn phím |
| Ô có Enter riêng | Ô tự dùng Enter (nhập mã, thêm thẻ…) gọi `e.preventDefault()` trong `onKeyDown`, hoặc gắn `data-enter="rieng"` — hook sẽ bỏ qua. Form đăng nhập không dùng hook (Enter = gửi) |
| Khi gửi | Nút Lưu `disabled={mutation.isPending}`; xong thì `toast.ok(...)` |
| Mở form | Drawer / HopThoai có form truyền `focusODau` — mở ra con trỏ ở ô nhập đầu (chỉ trên máy có chuột, tablet không bật bàn phím ảo). Form hiện ra trong khung đã mở sẵn (bấm "Sửa" trong Drawer chi tiết) thì gọi `useFocusODau(formRef)` trong form. `focusODau` cố ý là tuỳ chọn (không bật mặc định): Drawer xem chi tiết không nên giành con trỏ vào ô ghi chú / ô tìm đầu tiên |
| Khối nhập không phải `<form>` (mở tại chỗ, lưu bằng nút) | Bọc `<VungNhap>`, nút gửi của khối gắn `data-nut-luu` |
| Đóng khi chưa lưu | `const chuaLuu = useChuaLuu(banDau, form, idBanGhi)` rồi truyền `chuaLuu` cho Drawer / HopThoai: Esc / bấm nền / ✕ thì hỏi "Bỏ thay đổi?", tải lại trang thì trình duyệt hỏi. Lưu xong đóng bằng `setMo(false)` |
| Lỗi sau khi lưu | `useFocusLoiDau(formRef, mutation.error)` — con trỏ tới ô lỗi đầu. `FormField` tự gắn `aria-invalid` / `aria-describedby` khi con là một ô nhập |
| Kích thước | Prop `size` của Drawer / HopThoai. ≤8 ô: `md` (mặc định); 9–15 ô: `lg`, lưới 2 cột; >15 ô: `xl`, chia nhóm (`fieldset` + tiêu đề). Lưới 2 cột chỉ đặt trong khung rộng `lg`/`xl`: `grid gap-3 md:grid-cols-2`. Cửa sổ làm việc dạng bảng tính (nhập Excel): `HopThoai size="full"` — gần kín màn, nội dung `h-full flex flex-col`, bảng `<Table dinhTieuDe khungClassName="h-full max-h-none">` tự cuộn |
| Chọn khung | Form một thao tác giữa màn → `HopThoai`; xem chi tiết / form thêm-sửa (hộp giữa màn, rộng theo `size`) → `Drawer`; chỉ hỏi có/không → `ConfirmDialog`. Dưới 640px cả hai thành sheet đáy, cao tối đa 90dvh, chân tự chừa vùng thanh vuốt |
| Quy trình nhiều bước | `<CacBuoc buoc={[…]} hienTai={i}>` ở đầu khung (vd. nhập Excel: Chọn tệp nguồn → Ghép dữ liệu → Kiểm tra dữ liệu → Kết quả). Chỉ hiển thị; nút Quay lại / Tiếp tục đặt ở chân khung |

## 5. Danh sách và bảng

| | Quy định |
|---|---|
| Phân trang | Danh sách có thể vượt ~50 dòng **phải** phân trang **phía server**. Danh mục nhỏ cố định (CLB, khu, vai trò) thì không cần |
| Số dòng | Chọn **20 / 50 / 100**, mặc định 20 |
| Thanh phân trang | `Pagination` truyền đủ `tongSo`, `kichThuoc`, `onKichThuoc`, `cuonToi` (ref khung bảng) — hiện "41–60 / 1.234", số trang, đầu/cuối, đến trang, chọn số dòng. Điện thoại tự gọn còn ‹ trang › |
| Giữ trạng thái | `useTrangThaiUrl({ phamVi: clbDangChon, loc: LOC_MAC_DINH, sapXep })` (`lib/hooks`) — trang, số dòng, lọc, sắp xếp nằm trên URL; F5 / quay lại / gửi link không mất; đổi CLB, lọc, sắp xếp, số dòng tự về trang 1; số dòng nhớ theo màn. `LOC_MAC_DINH` khai báo là hằng ngoài component. |
| Về trang 1 | Khi đổi bộ lọc, chuỗi tìm, CLB đang xem |
| Tìm kiếm | Gõ là lọc, debounce 300ms, có nút xoá. Danh sách dùng `useTrangThaiUrl`: `const [chu, setChu] = useOTimUrl(ds.loc.search, (v) => ds.doiLoc({ search: v }))`; danh sách khác: `useDebouncedValue`. Không bắt bấm nút kính lúp |
| Hàng tìm + lọc | `<ThanhLoc tim={ô tìm} soDangLoc={n} cuoi={Xoá lọc / nút thêm}>{các ô lọc}</ThanhLoc>` cho hàng có ≥3 ô lọc. Máy tính / tablet: một hàng như cũ. Điện thoại: chỉ còn ô tìm + nút "Bộ lọc (n)", bấm mới hiện các ô lọc (mỗi ô rộng hết dòng). Hàng lọc dùng `flex-[1_1_150px]` tự xuống 2 ô / hàng thì không bắt buộc bọc |
| Bảng | `Table`, `Th`, `Td`. Cột số / tiền `align="right"`. Bảng dài (>20 dòng): `<Table dinhTieuDe>`; bảng ≥8 cột: `<Table dinhCotDau>` |
| Bảng trên điện thoại | `Table` **mặc định** hiện mỗi dòng thành một thẻ dưới 768px; nhãn từng ô tự lấy từ chữ tiêu đề cột (`Td nhan` để ghi đè). Tiêu đề thẻ: cột có `<Th tieuDeThe>` — đặt cho cột tên (khách, hội viên, nhân viên) khi nó không phải cột đầu; không đặt thì là cột đầu có chữ. Cột ô chọn đứng trước tiêu đề nằm ở góc phải thẻ, cột tiêu đề rỗng (nút thao tác) ở cuối thẻ. Ô không cần trên điện thoại: `Td anTrenThe`. Thẻ nên còn ≤6 dòng. Bảng lưới / ma trận phải giữ cột (ma trận quyền, lịch tuần): `<Table theTrenDienThoai={false}>` (cuộn ngang trong khung). Hàng tiêu đề ẩn nên không sắp xếp được bằng `Th` — cần thì thêm ô chọn sắp xếp `md:hidden` |
| Sắp xếp | Bấm tiêu đề cột: `<Th sapXep={huong} onSapXep={…}>` (mũi tên + `aria-sort` có sẵn). Không thêm ô chọn "Sắp xếp" riêng |
| Tải / lỗi / rỗng | Bọc trong `QueryState` (có nút Thử lại). Bảng: `kieu="bang"` để chờ bằng dòng giữ chỗ. Rỗng ghi rõ lý do ("Chưa có hội viên khớp bộ lọc") và `emptyAction` nếu có việc nên làm tiếp ("Thêm hội viên") |
| Khối thống kê trên danh sách | Không đẩy danh sách xuống khỏi màn đầu: khối phụ cho thu gọn và nhớ lựa chọn. Bảng phụ dài (vd. xếp hạng người bán) mặc định hiện 5 dòng + "Xem tất cả (N)" |

## 6. Phản hồi và thao tác nguy hiểm

| | Quy định |
|---|---|
| Xác nhận | Xoá / huỷ / ngừng / thu hồi → `ConfirmDialog danger` nêu rõ đối tượng ("Huỷ đăng ký của Nguyễn An?"). **Cấm** `window.confirm`, `alert` |
| Thao tác hàng loạt | Xác nhận kèm số lượng ("Chia 12 lead cho…") |
| Thông báo | Thành công: `toast.ok`; lỗi không gắn được vào ô: `toast.error` với câu nêu nguyên nhân + cách xử lý |
| Đang xử lý | Nút đang gửi bị khoá; tải dữ liệu dùng `QueryState` |

## 7. Điều hướng và khung màn

| | Quy định |
|---|---|
| Thêm màn | Thêm một dòng vào `NAV` (`components/shell/navigation.ts`) kèm quyền (`permissionAny` / `minRole`) và `nhom` (bắt buộc). Đặt dòng cạnh các mục cùng nhóm cho dễ đọc; menu tự gom. Tên mục trùng tên nhóm thì thêm `labelConKey` |
| Nhóm menu | 8 nhóm: Tổng quan & báo cáo · Khách tiềm năng · Hội viên · Bán hàng · Thu chi · Lịch & lớp · Nhân sự · Cài đặt (khoá `nav.nhom.*`, icon ở `AppShell`). Nhóm chỉ còn 1 mục thấy được thì hiện thẳng mục đó. Không thêm nhóm mới khi chưa cập nhật chuẩn này |
| Khung | `AppShell` lo sẵn: menu đứng yên, thu gọn còn icon (tự động dưới 1280px, nhớ lựa chọn), link "Bỏ qua đến nội dung", đổi màn thì con trỏ về `h1`. Màn không tự dựng menu / thanh điều hướng riêng |
| Điện thoại (<768px) | Thanh trên dính đỉnh (CLB · tìm màn · thông báo · tài khoản). **Thanh đáy**: tối đa 4 màn + nút "Menu"; màn mở đầu của vai trò đứng đầu, sau đó theo thứ tự ưu tiên `UU_TIEN_THANH_DUOI` (`navigation.ts`), chỉ màn người đó thấy. "Menu" mở ngăn kéo trái (`Drawer phia="trai"`) có cây menu đầy đủ, đổi ngôn ngữ, đăng xuất. Nhãn trên thanh đáy ≤10 ký tự: tên dài thì thêm `labelNganKey`. Đưa màn mới lên thanh đáy = thêm href vào `UU_TIEN_THANH_DUOI` (và icon vào `ICON_THANH_DUOI` của `AppShell` nếu trùng nhóm với mục khác) |
| Tiêu đề màn | `PageHeader` — đúng một `h1`, mô tả, nút hành động bên phải |
| Tìm màn | Ctrl+K / ⌘K hoặc nút kính lúp trên thanh trên (`TimMan`): liệt kê đúng các mục `NAV` người dùng thấy. Thêm màn vào `NAV` là tự tìm được |
| Đường dẫn | Màn chi tiết có URL riêng; trạng thái danh sách nằm trên URL (mục 5) |
| Màn bị tắt / thiếu quyền | Báo lý do, không để trang trắng |

## 8. Tiếp cận

| | Quy định |
|---|---|
| Focus | Không gỡ viền focus (`:focus-visible` toàn cục đã có) |
| `title=` | Chỉ để **bổ sung**. Thông tin cần cho thao tác phải hiện thành chữ (bàn phím và tablet không rê chuột được) |
| Hộp thoại | Dùng `Drawer` / `HopThoai` / `ConfirmDialog` (Radix: khoá focus, Esc đóng). Không tự dựng modal |
| Màu | Màu không là kênh duy nhất: trạng thái / mức (đạt, quá hạn, lỗi) kèm chữ hoặc biểu tượng có nhãn |
| Chuyển động | `globals.css` tắt animation / transition khi hệ điều hành bật "giảm chuyển động" — không cần gắn `motion-reduce:` từng chỗ; đừng dùng JS để chạy hiệu ứng lặp |

## 9. Chuỗi giao diện (i18n)

| | Quy định |
|---|---|
| Không viết cứng | Mọi chữ người dùng thấy đi qua `t('khoa')`, thêm vào **cả** `vi.json` và `en.json` |
| Khoá | Theo nhóm màn: `lead.*`, `hoiVien.*`… Khoá dùng chung đã có: `action.*` (Lưu, Huỷ, Tìm, Thêm, Bỏ thay đổi, Tiếp tục sửa, Xoá tìm kiếm), `nen.*`, `phanTrang.*`, `nav.nhom.*` — dùng lại, không tạo trùng |
| Vị trí | Chỉ thêm khoá vào khối của nhóm màn mình sửa (tránh xung đột khi nhiều nhánh cùng sửa file) |
| Kiểm | `npm run i18n-con-lai` không được tăng |

## 10. Checklist trước khi mở PR có giao diện

1. Màn cấp 1 dùng `PageHeader`, một `h1`; màn mới đã thêm vào `NAV` có quyền + nhóm.
2. Mọi ô có nhãn qua `FormField` hoặc `aria-label`; lỗi API gắn vào ô.
3. Form: `useEnterChuyenO(formRef)`; nút Lưu tìm được (`form=` / `data-nut-luu`); `useFocusLoiDau(formRef, loi)`.
4. Drawer / HopThoai có form: `size` theo số ô, `chuaLuu`, `focusODau`.
5. Danh sách lớn phân trang phía server; `useTrangThaiUrl` + `Pagination` đủ props (tổng, 20/50/100); bảng dài `dinhTieuDe`, rộng `dinhCotDau`; sắp xếp bằng `Th onSapXep`.
6. Tìm kiếm: gõ là lọc, debounce 300ms.
7. Xoá / huỷ / ngừng có `ConfirmDialog`; không `window.confirm` / `alert`.
8. Chỉ dùng `Button` (`size="icon"` có `aria-label`), `NhomChon` cho nhóm chọn một.
9. Không `text-[10px]` / `text-[11px]`; `text-2xs` chỉ cho pill.
10. Chỉ dùng token màu; không emoji làm icon.
11. Ô chọn >15 lựa chọn có tìm được.
12. Thông tin cần thiết không chỉ nằm trong `title=`.
13. Mở ở 1024px và 375px: không cuộn ngang cả trang, nút ≥40px; danh sách dùng trên điện thoại có `theTrenDienThoai` + `Td nhan`.
14. Chữ mới có trong `vi.json` + `en.json`, đúng khối của nhóm màn.
15. `npm run kiem-tra` sạch.
