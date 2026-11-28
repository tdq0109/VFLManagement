@AGENTS.md

# Frontend CRM VFL — quy tắc bắt buộc khi thêm / sửa màn

Chuẩn đầy đủ (lý do, bảng chọn component): `docs/CHUAN_UI.md`. Đọc nó trước khi làm màn mới hoặc đổi component trong `src/components/ui`.
Quy ước nhóm (git, commit, PR): `../CONTRIBUTING.md`. Backend đi kèm: `../backend/CLAUDE.md`.

## Cấu trúc

- Màn nghiệp vụ ở `src/features/<nhom>/`; route ở `src/app/(app)/<duong-dan>/page.tsx` chỉ gọi màn.
- Component nền chỉ import từ `@/components/ui` (cửa `index.ts`). Thiếu thứ gì thì **thêm vào component nền**, không chép thành bản riêng trong `features/`.
- Gọi API qua `src/features/<nhom>/api.ts` + TanStack Query. Đổi API thì sửa `api.ts` cùng PR với backend.
- Không đổi props của component mà nhóm màn khác đang import (`@/features/<nhom>`) trừ khi giữ tương thích ngược.

## Bắt buộc

1. **Thiết bị**: máy tính ≥1280px + tablet ngang 1024px + điện thoại 375–767px. Cỡ máy tính là gốc, nâng cho tablet bằng `max-xl:` (vd. `h-8 max-xl:h-10`), chỉnh cho điện thoại bằng `max-md:`; **không** viết `xl:` để thu nhỏ. Bảng tự thành thẻ trên điện thoại: cột tên không đứng đầu thì `<Th tieuDeThe>`; bảng ma trận / lịch `theTrenDienThoai={false}`. Hàng tìm + ≥3 ô lọc bọc `<ThanhLoc>`. Cố định ở đáy thì chừa `env(safe-area-inset-bottom)`; chiều cao dùng `dvh`.
2. **Màu**: chỉ token trong `tailwind.config.ts`. Không `#hex`, không `red-700` / `slate-500`… Viền ô nhập dùng `.field` (đã có `line-strong`).
3. **Chữ**: tối thiểu `text-xs`. `text-2xs` chỉ cho pill/badge. Cấm `text-[10px]`, `text-[11px]`.
4. **Nút**: luôn `<Button>`. Nút chỉ có icon: `size="icon"` + `aria-label`. Liên kết dạng chữ: `variant="link"`. Nhóm chọn một (≤5 giá trị, có thể kèm icon): `<NhomChon>`. Chip gợi ý / bật-tắt: `<Chip>`. Không tự style `<button>` — ngoại lệ là thẻ bấm được nhiều dòng và các trường hợp liệt kê ở CHUAN_UI §3.
5. **Ô nhập**: bọc `FormField` (nhãn hiển thị); không dùng placeholder làm nhãn. Lỗi API: `error={loi?.fieldError('truong')}`; `useFocusLoiDau(formRef, loi)` để con trỏ tới ô lỗi đầu.
6. **Bàn phím trong form**: Enter sang ô kế; ô cuối Enter → nhảy tới nút Lưu, **không tự lưu**; Ctrl+Enter lưu; bỏ qua Enter khi `e.isComposing || e.keyCode === 229` (bộ gõ tiếng Việt). Dùng `useEnterChuyenO(formRef)` (`@/lib/hooks/useEnterChuyenO`), không tự viết lại; nút Lưu ở chân Drawer gắn `form="<id form>"`. Ô tự dùng Enter thì `e.preventDefault()`. Không áp cho form đăng nhập.
7. **Ô chọn**: ≤15 lựa chọn → `<select className="field">`; >15 hoặc danh sách người → `<ChonMot>`; chọn nhiều → `MultiSelect`.
8. **Danh sách**: có thể vượt ~50 dòng → phân trang phía server. Trạng thái bằng `useTrangThaiUrl({ phamVi, loc: HANG_LOC, sapXep })` (trang/lọc/sắp xếp/số dòng trên URL, tự về trang 1). `Pagination` truyền đủ `tongSo`, `kichThuoc`, `onKichThuoc`, `cuonToi`. Bảng dài `<Table dinhTieuDe>`, ≥8 cột `dinhCotDau`, sắp xếp bằng `<Th sapXep onSapXep>`. Chờ tải bảng: `QueryState kieu="bang"`.
9. **Tìm kiếm**: gõ là lọc, debounce 300ms — trong danh sách dùng `useOTimUrl` (giữ chữ tại chỗ, ghi URL sau 300ms), chỗ khác `useDebouncedValue`. Không bắt bấm nút kính lúp.
10. **Tải / lỗi / rỗng**: bọc `QueryState`. Nút gửi `disabled={m.isPending}`; xong `toast.ok`.
11. **Thao tác nguy hiểm** (xoá, huỷ, ngừng, thu hồi): `ConfirmDialog danger` nêu rõ đối tượng. Cấm `window.confirm`, `alert`.
12. **Khung**: form một thao tác → `HopThoai`; thêm/sửa/xem chi tiết → `Drawer`. Có form thì truyền `size` (≤8 ô `md`, 9–15 ô `lg` + 2 cột, >15 ô `xl` + chia nhóm), `chuaLuu={useChuaLuu(banDau, form, id)}`, `focusODau`. Không tự dựng modal.
13. **Tab**: các phần của màn / hồ sơ dùng `<ThanhTab>` (có role tab sẵn); tab cấp màn đưa lên URL `?tab=`.
14. **Màn mới**: `PageHeader` (một `h1`) + một dòng trong `NAV` (`src/components/shell/navigation.ts`) kèm quyền và `nhom` thuộc 8 nhóm (`nav.nhom.*`).
15. **Khối phụ trên danh sách** (thống kê, xếp hạng) không đẩy danh sách khỏi màn đầu: cho thu gọn; bảng phụ dài mặc định 5 dòng + "Xem tất cả (N)".
16. **Chữ giao diện**: qua `t()`, thêm vào **cả** `src/lib/i18n/vi.json` và `en.json`, trong khối khoá của nhóm màn mình. Dùng lại khoá chung `action.*`, `nen.*`, `phanTrang.*` trước khi tạo khoá mới.
17. `title=` chỉ để bổ sung; thông tin cần cho thao tác phải hiện thành chữ.

## Trước khi báo xong

- `npm run kiem-tra` (tsc + eslint + build) sạch; `npm run i18n-con-lai` không tăng.
- Tự soát checklist §10 của `docs/CHUAN_UI.md`, nhất là: mở ở 1024px và 375px không cuộn ngang cả trang.
