import type { IsoDateTime } from '@/features/dat-lich/types';
import type { Vnd } from '@/lib/api/types';

/* Kiểu + khoá i18n của nhãn nhóm Bán vé ngày tại quầy. Hai bảng nhãn dưới đây
   chứa khoá i18n; riêng VAO_KET thì không, nó là quy tắc nghiệp vụ.

   Mấy giả định còn chờ thu ngân thật xác nhận: một thu ngân mở tối đa một ca
   đang mở tại một CLB; huỷ giao dịch chỉ trong ca đang mở; đóng ca lệch bao
   nhiêu cũng cho đóng nhưng phải ghi lý do; khách vãng lai không bắt buộc để
   lại thông tin. */

export type PhuongThuc = 'tien-mat' | 'chuyen-khoan' | 'the';

export const PHUONG_THUC_KHOA: Record<PhuongThuc, string> = {
  'tien-mat': 'quay.phuongThuc.tien-mat',
  'chuyen-khoan': 'quay.phuongThuc.chuyen-khoan',
  the: 'quay.phuongThuc.the',
};

export const PHUONG_THUC_ORDER: PhuongThuc[] = ['tien-mat', 'chuyen-khoan', 'the'];

/** Chỉ tiền mặt mới đi vào két. Chuyển khoản và thẻ vào tài khoản ngân hàng,
    không tính vào tiền mặt kỳ vọng cuối ca. */
export const VAO_KET: Record<PhuongThuc, boolean> = {
  'tien-mat': true,
  'chuyen-khoan': false,
  the: false,
};

export type TrangThaiCa = 'dang-mo' | 'da-dong';

export const TRANG_THAI_CA_KHOA: Record<TrangThaiCa, string> = {
  'dang-mo': 'quay.trangThaiCa.dang-mo',
  'da-dong': 'quay.trangThaiCa.da-dong',
};

export interface DongHang {
  sanPhamId: string;
  ten: string;
  /** QĐ1: đơn giá niêm yết CHƯA VAT. */
  donGia: Vnd;
  soLuong: number;
  /** Thuế suất 0..1 — VAT cộng thêm theo dòng. Lịch sử giao dịch không có thì coi 0. */
  thueSuat?: number;
}

/** Yêu cầu huỷ đang chờ duyệt của một giao dịch (PAY-13). */
export interface YeuCauHuyDangCho {
  id: string;
  lyDo: string;
  nguoiYeuCauId: string;
  nguoiYeuCauTen: string;
  luc: IsoDateTime;
}

/** Nguồn của giao dịch trong ca: bán tại quầy, phiếu thu tiền mặt của hợp đồng, phiếu chi. */
export type NguonGiaoDich = 'quay' | 'hop-dong' | 'khac';

export interface GiaoDich {
  id: string;
  maGiaoDich: string;
  dong: DongHang[];
  /** Âm với phiếu chi (hoàn tiền mặt từ két). */
  tongTien: Vnd;
  phuongThuc: PhuongThuc;
  /** Khách vãng lai: để trống nếu khách không cho thông tin. */
  khachTen?: string | null;
  khachSdt?: string | null;
  luc: IsoDateTime;
  /** Chỉ true khi yêu cầu huỷ đã được DUYỆT — lúc đó mới rơi khỏi mọi tổng. */
  daHuy: boolean;
  lyDoHuy?: string | null;
  nguon?: NguonGiaoDich;
  thuNganId?: string;
  thuNganTen?: string;
  /** Có yêu cầu huỷ đang chờ duyệt: giao dịch VẪN tính tiền cho tới khi được duyệt. */
  yeuCauHuy?: YeuCauHuyDangCho | null;
}

export interface CaThuNgan {
  id: string;
  maCa: string;
  thuNganId: string;
  thuNganTen: string;
  locationId: string;
  locationName?: string;
  moLuc: IsoDateTime;
  dongLuc?: IsoDateTime;
  /** Tiền mặt có sẵn trong két lúc mở ca. */
  tienDauCa: Vnd;
  /** Tiền mặt đếm được lúc đóng ca. Chỉ có khi đã đóng. */
  tienDemCuoiCa?: Vnd;
  ghiChuDongCa?: string | null;
  trangThai: TrangThaiCa;
  giaoDich: GiaoDich[];
  /** Ca do chính người đang đăng nhập giữ. Ca đang mở của người khác vẫn trả về để người
      nhận ca bấm Chuyển ca, nhưng không bán vào được. */
  cuaToi?: boolean;
  /** Ngày làm việc 'YYYY-MM-DD' (ngày mở ca theo giờ CLB). */
  ngayLamViec?: string;
  nhanTuCaId?: string | null;
  nguoiDongTen?: string | null;
  /** Số backend tính, để đối chiếu — màn vẫn tự tính từ giaoDich. */
  tienMatKyVong?: Vnd;
  soYeuCauHuyCho?: number;
  /* PAY-15: người thứ hai (Quản lý CLB / Kế toán, khác người thu) đối soát ca đã chốt. */
  doiSoatLuc?: IsoDateTime | null;
  nguoiDoiSoatTen?: string | null;
  ghiChuDoiSoat?: string | null;
  /* SRS v2.2 (sau demo): tổng thu − chi của CẢ ca theo phương thức — gồm cả phiếu thu hợp đồng chuyển
     khoản / thẻ do thu ngân này lập trong giờ ca (không qua két), để cuối tháng kế toán đối chiếu. */
  tongTienMat?: Vnd;
  tongChuyenKhoan?: Vnd;
  tongThe?: Vnd;
  /** V73: session opened by the system — no single holder, anyone working shifts at the club uses it. */
  automatic?: boolean;
  /** V73: closed by the system at closing time — cash not counted (counted = expected). */
  autoClosed?: boolean;
}

/** Sản phẩm bán được tại quầy (vé ngày, phụ kiện…). */
export interface HangQuay {
  id: string;
  maSanPham: string;
  ten: string;
  /** Giá niêm yết CHƯA VAT (QĐ1). */
  gia: Vnd;
  /** day_pass | pool_ticket | retail */
  loai?: string;
  /** Thuế suất 0..1 — VAT cộng thêm khi tính tiền. */
  thueSuat?: number;
}

export interface MoCaInput {
  locationId: string;
  tienDauCa: Vnd;
}

export interface DongCaInput {
  tienDemCuoiCa: Vnd;
  ghiChu?: string;
}

export interface BanHangInput {
  dong: DongHang[];
  phuongThuc: PhuongThuc;
  khachTen?: string;
  khachSdt?: string;
}

/* Giám sát ca và sổ giao dịch. Ba kiểu dưới đây chỉ mô tả dữ liệu, luật đọc nó
   nằm ở giamSat.ts.

   Còn chờ đội .NET chốt: danh sách ca trả kèm giaoDich của từng ca, và lọc theo
   khoảng ngày dựa trên moLuc (giờ mở ca) chứ không phải giờ đóng. */

/** Bộ lọc của màn Giám sát ca. Mọi trường đều tuỳ chọn. */
export interface BoLocGiamSat {
  /** 'YYYY-MM-DD' — theo giờ mở ca. */
  tuNgay?: string;
  denNgay?: string;
  locationId?: string;
  thuNganId?: string;
  trangThai?: TrangThaiCa;
  /** Chỉ hiện ca có dấu hiệu cần chú ý — xem `chuYCuaCa()`. */
  chiCanChuY?: boolean;
}

/** Một dòng trong sổ giao dịch: giao dịch kèm ca đã sinh ra nó. Giao dịch nằm
    lồng trong ca nên tự nó không biết ai bán, ở đâu. */
export interface DongSoGiaoDich extends GiaoDich {
  caId: string;
  maCa: string;
  thuNganId: string;
  thuNganTen: string;
  locationId: string;
  locationName?: string;
}

/* Chuyển ca và chốt ngày, xem chuyenCa.ts: mở ca lấy giờ thật lúc bấm nút;
   chuyển ca là một thao tác, tiền đầu ca sau lấy thẳng từ tiền đếm của ca
   trước; chốt ngày tổng kết cả ngày rồi khoá lại. */

export interface ChuyenCaInput {
  /** Tiền mặt đếm được cuối ca đang chạy. Cũng chính là tiền đầu ca kế tiếp. */
  tienDemCuoiCa: Vnd;
  ghiChu?: string;
}

export interface KetQuaChuyenCa {
  caDaDong: CaThuNgan;
  caMoi: CaThuNgan;
}

/** Bản ghi "ngày này đã chốt". Có bản ghi = ngày đã khoá. */
export interface ChotNgay {
  id: string;
  /** Ngày làm việc 'YYYY-MM-DD' — ca đêm thuộc về ngày mở, xem khungCa.ts. */
  ngay: string;
  locationId: string;
  locationName?: string;
  chotLuc: IsoDateTime;
  nguoiChotId: string;
  nguoiChotTen: string;
  ghiChu?: string | null;
  soCa?: number;
  tienMat?: Vnd;
  chuyenKhoan?: Vnd;
  the?: Vnd;
  tienMatKyVong?: Vnd;
  tienMatDem?: Vnd;
  chenhLech?: number;
  /** V73: saved by the system at closing time; waits for a manager / accountant review. */
  automatic?: boolean;
  reviewedAt?: IsoDateTime | null;
  reviewerName?: string | null;
  reviewNote?: string | null;
}

/** V73: monthly cash summary of a club, saved by the system on the 1st of the next month. */
export interface MonthSummary {
  month: string;
  locationId: string;
  cashIn: Vnd;
  transferIn: Vnd;
  cardIn: Vnd;
  otherIn: Vnd;
  refundOut: Vnd;
  net: Vnd;
  paymentCount: number;
  closedDayCount: number;
  unreviewedDayCount: number;
  expectedCash: Vnd;
  countedCash: Vnd;
  savedAt: IsoDateTime;
}

/* Huỷ phiếu thu nhập sai (PAY-13): người lập gửi yêu cầu, người khác duyệt. */

export type TrangThaiYeuCauHuy = 'cho-duyet' | 'da-duyet' | 'tu-choi' | 'da-rut';

export interface YeuCauHuy {
  id: string;
  trangThai: TrangThaiYeuCauHuy;
  giaoDichId: string;
  maGiaoDich: string;
  tongTien: Vnd;
  phuongThuc: PhuongThuc;
  nguon: NguonGiaoDich;
  caId?: string | null;
  maCa?: string | null;
  locationId: string;
  locationName?: string;
  lyDo: string;
  nguoiYeuCauId: string;
  nguoiYeuCauTen: string;
  luc: IsoDateTime;
  nguoiLapPhieuId: string;
  nguoiLapPhieuTen: string;
  nguoiQuyetId?: string | null;
  nguoiQuyetTen?: string | null;
  quyetLuc?: IsoDateTime | null;
  ghiChuQuyet?: string | null;
  /** Người đang đăng nhập duyệt / từ chối được yêu cầu này (có quyền, không phải người gửi
      hay người lập phiếu). */
  duyetDuoc: boolean;
}

export interface ChotNgayInput {
  ngay: string;
  locationId: string;
  ghiChu?: string;
}

/** Một ngày làm việc của một CLB, kèm trạng thái chốt. */
export interface NgayLamViecQuay {
  ngay: string;
  locationId: string;
  ca: CaThuNgan[];
  chotNgay: ChotNgay | null;
}
