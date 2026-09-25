/* Màn nào lấy dữ liệu thật, màn nào còn chạy bằng dữ liệu mẫu.

   Backend Spring hiện có API cho nhóm Khách tiềm năng và nhóm Sản phẩm (kèm
   Khuyến mãi). Bản trước ẩn hẳn các màn còn lại khỏi menu và chặn URL, nên nhìn
   giao diện chỉ thấy đúng một màn.
   Giờ mọi màn đều mở: màn đã nối API gọi backend thật, màn chưa nối được proxy
   /api/* chuyển sang bộ giả lập (tools/mock-dotnet.mjs) và có dải nhắc "dữ liệu
   mẫu" ở đầu màn để không ai nhầm với số liệu thật.

   THÊM API CHO MỘT NHÓM: đưa href của màn đó vào MAN_CO_API. Định tuyến proxy,
   dải nhắc và trang mặc định tự đổi theo — không sửa chỗ nào khác.

   Tệp này chạy ở cả proxy.ts (edge), server component lẫn trình duyệt, nên
   không được import gì nặng hay `server-only`. */

/** Màn đã nối backend thật, theo href trong menu. */
const MAN_CO_API: readonly string[] = ['/lead', '/san-pham', '/nhan-vien', '/quan-tri/doanh-nghiep'];

/** Màn trong menu ↔ tiền tố endpoint của nó.

    Một màn có thể dùng nhiều tiền tố (Sản phẩm kèm Khuyến mãi), và nhiều màn có
    thể chung một tiền tố (Bán vé ngày và Giám sát ca cùng /ban-hang-quay). */
const NHOM: readonly { href: string; api: readonly string[] }[] = [
  { href: '/tong-quan', api: ['/tong-quan'] },
  { href: '/lead', api: ['/lead'] },
  { href: '/hoi-vien', api: ['/hoi-vien'] },
  { href: '/nhan-vien', api: ['/nhan-vien', '/nhan-su'] },
  { href: '/san-pham', api: ['/san-pham', '/khuyen-mai', '/voucher'] },
  { href: '/dat-lich', api: ['/dat-lich'] },
  { href: '/ban-hang/quay', api: ['/ban-hang-quay'] },
  { href: '/ban-hang/giam-sat-ca', api: ['/ban-hang-quay'] },
  { href: '/ban-hang/hop-dong', api: ['/hop-dong'] },
  { href: '/quan-tri/doanh-nghiep', api: ['/quan-tri'] },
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

/** Tiền tố endpoint đã có ở backend thật — proxy /api/* dùng để chọn đích.

    Tiền tố của màn chưa nối API không nằm ở đây, nên mọi lời gọi của chúng đi
    sang bộ giả lập. Endpoint /auth/* có route handler riêng, không qua đây. */
const API_CO_THAT: readonly string[] = NHOM.filter((n) => manDaNoiApi(n.href)).flatMap(
  (n) => n.api,
);

/** Đường dẫn API (bắt đầu bằng `/`) này có backend thật không.

    Đường dẫn lạ — nhóm chưa khai báo trong NHOM — coi như đã có thật: thà để
    backend trả 404 rõ ràng còn hơn im lặng lấy số liệu mẫu. */
export function apiCoThat(duongDan: string): boolean {
  const nhomBiet = NHOM.flatMap((n) => n.api);
  if (!nhomBiet.some((tienTo) => khop(duongDan, tienTo))) return true;
  return API_CO_THAT.some((tienTo) => khop(duongDan, tienTo));
}

/** Màn mở khi vào `/`: màn đã nối API đầu tiên trong danh sách cho trước.

    Cố ý không lấy màn đầu menu: trang mặc định nên là dữ liệu thật, không phải
    dữ liệu mẫu. */
export function manMacDinh(tatCa: readonly string[]): string {
  return tatCa.find(manDaNoiApi) ?? MAN_CO_API[0] ?? '/lead';
}
