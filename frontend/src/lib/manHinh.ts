/* Màn nào đã nối backend thật, và khi nào được phép dùng bộ dữ liệu mẫu.

   TRƯỚC TÍCH HỢP (nhánh tdq0109): proxy /api/* tự chọn bộ giả lập cho mọi tiền
   tố chưa nằm trong danh sách "đã nối API". Sau khi nhập nhánh hội viên, cách
   đó sai ở hai điểm: các nhóm /v1/memberships, /v1/membership-plans,
   /v1/customers... đã có API thật ở backend Spring, và một fallback tự động
   biến lỗi backend thành số liệu mẫu trông như thành công.

   SAU TÍCH HỢP: mặc định mọi lời gọi đi tới backend thật. Bộ giả lập chỉ chạy
   khi bật cờ rõ ràng VFL_MOCK_API=1 và NODE_ENV !== 'production' (xem
   lib/server/mockDotnet.ts). Không có đường nào bật mock ở production.

   THÊM API CHO MỘT NHÓM: đưa href của màn đó vào MAN_CO_API. Dải nhắc "dữ liệu
   mẫu" và trang mặc định tự đổi theo.

   Tệp này chạy ở cả proxy.ts (edge), server component lẫn trình duyệt, nên
   không được import gì nặng hay `server-only`. */

/** Màn đã nối backend thật, theo href trong menu.

    Căn cứ là controller có thật ở `crm/src/main/java/vn/vfl/crm/controller`,
    không phải tên màn:

      /tong-quan     → TongQuanController        /api/v1/tong-quan
      /check-in      → CheckInQuayController     /api/v1/check-in (đợt D, CHK-01…07, CHK-10)
      /lead          → LeadFlowController, LeadHoSoController, LeadBaoCaoController  /api/v1/lead
      /san-pham      → SanPhamController         /api/v1/san-pham
                       KhuyenMaiController       /api/v1/khuyen-mai
                       VoucherController         /api/v1/voucher
      /hoi-vien      → HoiVienController         /api/v1/memberships
                       MembershipController      /api/v1/membership-plans
                       ChangeRequestController   /api/v1/membership-change-requests
                       FreezeController          /api/v1/membership-freezes
      /khach-hang    → CustomerController        /api/v1/customers
      /nhan-vien     → NhanVienController        /api/v1/nhan-vien
                       NhanSuController          /api/v1/nhan-su
                       EmployeeController        /api/v1/employees
      /tai-khoan     → TaiKhoanController        /api/v1/accounts
      /quan-tri/doanh-nghiep → TenantAdminController /api/v1/quan-tri/tenant
      /lich-pt       → LichPtController          /api/v1/lich-pt
      /clb           → ClbController             /api/v1/clb
      /ban-hang/quay, /ban-hang/giam-sat-ca
                     → PosController             /api/v1/pos (ca thu ngân, bán tại quầy, huỷ phiếu)
      /ban-hang/duyet-giam → DuyetGiamTayController /api/v1/duyet-giam (đợt C, ORD-01)
      /ban-hang/hoan-tien  → TienController       /api/v1/refund-requests (+ /api/v1/cong-no,
                                                  /api/v1/payments/{id}/bien-nhan) (đợt C) */
const MAN_CO_API: readonly string[] = [
  /* Tổng quan (RPT-01…05, RPT-07): TongQuanController — một lần gọi /v1/tong-quan. */
  '/tong-quan',
  /* Check-in tại quầy (CHK-01…07, CHK-10, PTB-06): CheckInQuayController. */
  '/check-in',
  '/lead',
  '/san-pham',
  '/hoi-vien',
  '/khach-hang',
  '/nhan-vien',
  '/tai-khoan',
  /* Tài khoản của tôi: TaiKhoanCuaToiController (mọi người đã đăng nhập). */
  '/tai-khoan-cua-toi',
  /* Vai trò & quyền (SYS-03): QuyenVaiTroController. */
  '/vai-tro-quyen',
  /* Màn Hợp đồng đã nối API thật từ khi HopDongController có mặt (danh sách, chi tiết, tạo,
     chuyển bước, thu tiền, xác nhận thanh toán). Thiếu dòng này thì `duLieuMau()` trả true và
     màn treo dải "Dữ liệu mẫu" trong khi mọi lời gọi đều đi tới backend thật — một lời cảnh
     báo sai còn tệ hơn không cảnh báo, vì nó dạy người dùng bỏ qua dải đó. */
  '/ban-hang/hop-dong',
  /* Đơn phí dịch vụ (ORD-06, đợt E): DonPhiDichVuController. */
  '/ban-hang/phi-dich-vu',
  /* Gói sắp hết hạn & tái tục (RPT-07, đợt F): TaiTucController. */
  '/tai-tuc',
  '/quan-tri/doanh-nghiep',
  '/lich-pt',
  '/clb',
  '/ban-hang/quay',
  '/ban-hang/giam-sat-ca',
  '/ban-hang/duyet-giam',
  '/ban-hang/hoan-tien',
  /* SRS v2.2 (sau demo 24/10): PhieuThuController, LopNhomController, BaoCaoChotNgayController. */
  '/ban-hang/phieu-thu',
  '/ban-hang/doi-soat-thang',
  '/lop-nhom',
  '/bao-cao-ngay',
  /* Máy chấm công khuôn mặt (V60): ThietBiKhuonMatController. */
  '/thiet-bi-khuon-mat',
];

/** Màn trong menu ↔ tiền tố endpoint của nó.

    Tiền tố viết đầy đủ kèm `/v1` vì DOTNET_API_URL trỏ tới gốc `/api` của
    backend, không phải `/api/v1`. Một màn có thể dùng nhiều tiền tố, và nhiều
    màn có thể chung một tiền tố. */
const NHOM: readonly { href: string; api: readonly string[] }[] = [
  { href: '/tong-quan', api: ['/v1/tong-quan'] },
  { href: '/check-in', api: ['/v1/check-in'] },
  { href: '/thiet-bi-khuon-mat', api: ['/v1/thiet-bi-khuon-mat'] },
  { href: '/lead', api: ['/v1/lead', '/v1/leads', '/v1/ve-trai-nghiem'] },
  {
    href: '/hoi-vien',
    api: [
      '/v1/memberships',
      '/v1/membership-plans',
      '/v1/membership-change-requests',
      '/v1/membership-freezes',
      /* Chọn phiên bản khi tái tục gói (productVersions). */
      '/v1/catalog',
      '/v1/access',
    ],
  },
  { href: '/khach-hang', api: ['/v1/customers'] },
  { href: '/nhan-vien', api: ['/v1/nhan-vien', '/v1/nhan-su', '/v1/employees'] },
  { href: '/tai-khoan', api: ['/v1/accounts'] },
  { href: '/tai-khoan-cua-toi', api: ['/v1/tai-khoan-cua-toi'] },
  { href: '/vai-tro-quyen', api: ['/v1/vai-tro-quyen'] },
  { href: '/san-pham', api: ['/v1/san-pham', '/v1/khuyen-mai', '/v1/voucher'] },
  { href: '/dat-lich', api: ['/v1/schedules', '/v1/dat-lich'] },
  { href: '/ban-hang/quay', api: ['/v1/pos', '/v1/ban-hang-quay'] },
  { href: '/ban-hang/giam-sat-ca', api: ['/v1/pos', '/v1/ban-hang-quay'] },
  { href: '/ban-hang/duyet-giam', api: ['/v1/duyet-giam'] },
  { href: '/ban-hang/hoan-tien', api: ['/v1/refund-requests'] },
  { href: '/ban-hang/phieu-thu', api: ['/v1/phieu-thu'] },
  { href: '/ban-hang/doi-soat-thang', api: ['/v1/doi-soat-thang'] },
  { href: '/lop-nhom', api: ['/v1/lop-nhom'] },
  { href: '/bao-cao-ngay', api: ['/v1/bao-cao'] },
  {
    href: '/ban-hang/hop-dong',
    api: ['/v1/orders', '/v1/contracts', '/v1/hop-dong', '/v1/cong-no', '/v1/payments'],
  },
  { href: '/ban-hang/phi-dich-vu', api: ['/v1/don-phi-dich-vu'] },
  { href: '/tai-tuc', api: ['/v1/tai-tuc'] },
  { href: '/quan-tri/doanh-nghiep', api: ['/v1/quan-tri'] },
  /* Tab "Lịch làm của tôi" gọi /v1/nhan-su/xep-ca/cua-toi. */
  { href: '/lich-pt', api: ['/v1/lich-pt', '/v1/nhan-su'] },
  { href: '/clb', api: ['/v1/clb'] },
];

function khop(duongDan: string, tienTo: string): boolean {
  return duongDan === tienTo || duongDan.startsWith(`${tienTo}/`);
}

/** Màn có href này đã nối API thật chưa. */
export function manDaNoiApi(href: string): boolean {
  return MAN_CO_API.some((h) => khop(href, h));
}

/** Màn đang mở tại pathname này có chạy bằng dữ liệu mẫu không.

    Trả false cho đường dẫn không thuộc màn nào (trang đăng nhập, 404) — dải
    nhắc chỉ hiện đúng chỗ đang xem dữ liệu mẫu. */
export function duLieuMau(pathname: string): boolean {
  const man = NHOM.map((n) => n.href)
    .filter((h) => khop(pathname, h))
    .sort((a, b) => b.length - a.length)[0];
  return man !== undefined && !manDaNoiApi(man);
}

/** Tiền tố endpoint đã có ở backend thật. */
const API_CO_THAT: readonly string[] = NHOM.filter((n) => manDaNoiApi(n.href)).flatMap(
  (n) => n.api,
);

/** Đường dẫn API (bắt đầu bằng `/`) này có backend thật không.

    CHỈ dùng để quyết định có được phép lấy dữ liệu mẫu hay không KHI bộ giả lập
    đã được bật bằng cờ. Khi cờ tắt — mặc định, và luôn luôn ở production —
    proxy không hỏi hàm này: mọi thứ đi tới backend thật.

    Đường dẫn lạ (nhóm chưa khai báo trong NHOM) coi như đã có thật: thà để
    backend trả 404 rõ ràng còn hơn im lặng lấy số liệu mẫu. */
export function apiCoThat(duongDan: string): boolean {
  const nhomBiet = NHOM.flatMap((n) => n.api);
  if (!nhomBiet.some((tienTo) => khop(duongDan, tienTo))) return true;
  return API_CO_THAT.some((tienTo) => khop(duongDan, tienTo));
}

/** Màn mở khi vào `/`: màn đã nối API đầu tiên trong danh sách cho trước. */
export function manMacDinh(tatCa: readonly string[]): string {
  return tatCa.find(manDaNoiApi) ?? MAN_CO_API[0] ?? '/lead';
}

/** Như `manMacDinh` nhưng KHÔNG rơi về màn ngoài danh sách: `undefined` khi trong danh sách
    (thường là menu đã lọc theo quyền) không có màn nào đã nối API. */
export function manMacDinhTrong(tatCa: readonly string[]): string | undefined {
  return tatCa.find(manDaNoiApi);
}
