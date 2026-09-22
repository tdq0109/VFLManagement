import type { IsoDate, Vnd } from '@/lib/api/types';

/* ============================================================================
   VOUCHER — khác KHUYẾN MÃI ở một chỗ duy nhất nhưng quyết định cả mô hình:

   · Khuyến mãi TỰ ĐỘNG áp cho mọi khách mua sản phẩm trong kỳ. Không ai phải
     làm gì, và không có gì để đếm.
   · Voucher phải XUẤT TRÌNH MÃ, và mỗi lượt tiêu được ghi sổ để đếm giới hạn,
     truy lại ai dùng, và chặn dùng lại.

   Hai kiểu phát hành:
   · `chung` — một mã duy nhất (mã của chính đợt), ai biết cũng tiêu được; chặn
     bằng giới hạn tổng lượt và giới hạn mỗi khách.
   · `ma-le` — sinh ra N mã riêng, mỗi mã tiêu đúng một lần, phát vô danh hoặc
     phát đích danh cho từng khách.

   MỌI SỐ TIỀN LÀ CHƯA VAT, giống màn Sản phẩm.
   ============================================================================ */

export type LoaiDotVoucher = 'chung' | 'ma-le';

export const LOAI_DOT_KHOA: Record<LoaiDotVoucher, string> = {
  chung: 'voucher.loai.chung',
  'ma-le': 'voucher.loai.ma-le',
};

export const LOAI_DOT_ORDER: LoaiDotVoucher[] = ['chung', 'ma-le'];

/** Ba kiểu loại trừ nhau — DB chặn bằng ck_voucher_campaigns_benefit. */
export type LoaiUuDai = 'so-tien' | 'phan-tram' | 'tang-them';

export const LOAI_UU_DAI_KHOA: Record<LoaiUuDai, string> = {
  'so-tien': 'voucher.uuDai.so-tien',
  'phan-tram': 'voucher.uuDai.phan-tram',
  'tang-them': 'voucher.uuDai.tang-them',
};

export const LOAI_UU_DAI_ORDER: LoaiUuDai[] = ['so-tien', 'phan-tram', 'tang-them'];

/** Cùng bộ mã với trạng thái khuyến mãi — suy từ ngày và cờ kích hoạt. */
export type TrangThaiDot = 'dang-chay' | 'sap-toi' | 'het-han' | 'tam-dung';

export const TRANG_THAI_DOT_KHOA: Record<TrangThaiDot, string> = {
  'dang-chay': 'khuyenMai.trangThai.dang-chay',
  'sap-toi': 'khuyenMai.trangThai.sap-toi',
  'het-han': 'khuyenMai.trangThai.het-han',
  'tam-dung': 'khuyenMai.trangThai.tam-dung',
};

export const TRANG_THAI_DOT_ORDER: TrangThaiDot[] = ['dang-chay', 'sap-toi', 'tam-dung', 'het-han'];

/** "Hết hạn" không có trong DB: nó suy từ ngày kết thúc của đợt, và chỉ che
    trạng thái "chưa dùng" — mã đã tiêu vẫn là "đã dùng" dù đợt đã đóng. */
export type TrangThaiMa = 'chua-dung' | 'da-dung' | 'thu-hoi' | 'het-han';

export const TRANG_THAI_MA_KHOA: Record<TrangThaiMa, string> = {
  'chua-dung': 'voucher.trangThaiMa.chua-dung',
  'da-dung': 'voucher.trangThaiMa.da-dung',
  'thu-hoi': 'voucher.trangThaiMa.thu-hoi',
  'het-han': 'voucher.trangThaiMa.het-han',
};

export const TRANG_THAI_MA_ORDER: TrangThaiMa[] = ['chua-dung', 'da-dung', 'het-han', 'thu-hoi'];

export interface DotVoucher {
  id: string;
  ma: string;
  ten: string;
  loai: LoaiDotVoucher;
  loaiUuDai: LoaiUuDai;
  soTienGiam?: Vnd;
  /** 0–1, không phải 0–100. */
  phanTramGiam?: number;
  /** Trần giảm bằng tiền khi giảm theo phần trăm. */
  giamToiDa?: Vnd;
  tangBuoi?: number;
  tangThang?: number;
  tangNgay?: number;
  tuNgay: IsoDate;
  denNgay: IsoDate;
  donToiThieu?: Vnd;
  gioiHanTong?: number;
  gioiHanMoiKhach?: number;
  /** Đợt được phép kéo giá xuống dưới giá sàn — từng lượt vẫn cần Giám đốc duyệt. */
  choPhaSan: boolean;
  kichHoat: boolean;
  /** Rỗng/bỏ trống = áp mọi sản phẩm. */
  sanPhamIds?: string[];
  /** Số mã lẻ đã sinh; đợt mã dùng chung luôn là 0. */
  daPhatHanh: number;
  daDung: number;
  /** null = không giới hạn tổng lượt. */
  conLai?: number | null;
}

export interface MaVoucher {
  id: string;
  ma: string;
  dotId: string;
  dotMa: string;
  dotTen: string;
  khachHangId?: string;
  khachHangTen?: string;
  trangThai: TrangThaiMa;
  phatHanhLuc: string;
  dungLuc?: string;
  thuHoiLuc?: string;
  lyDoThuHoi?: string;
}

/** Kết quả chấm một mã. `hopLe: false` thì đọc thẳng `lyDo` — máy chủ trả câu
    tiếng Việt cho người bán đọc lại với khách, không phải mã lỗi kỹ thuật. */
export interface KetQuaKiemMa {
  hopLe: boolean;
  lyDo?: string;
  dot?: DotVoucher;
  voucherId?: string;
  soTienGiam: Vnd;
  tangBuoi?: number;
  tangThang?: number;
  tangNgay?: number;
  duoiGiaSan: boolean;
  /** Phải Giám đốc bấm duyệt mới tiêu được. */
  canDuyet: boolean;
}

export interface DotVoucherInput {
  ma: string;
  ten: string;
  loai: LoaiDotVoucher;
  loaiUuDai: LoaiUuDai;
  soTienGiam?: Vnd;
  phanTramGiam?: number;
  giamToiDa?: Vnd;
  tangBuoi?: number;
  tangThang?: number;
  tangNgay?: number;
  tuNgay: string;
  denNgay: string;
  donToiThieu?: Vnd;
  gioiHanTong?: number;
  gioiHanMoiKhach?: number;
  choPhaSan: boolean;
  kichHoat: boolean;
  sanPhamIds?: string[];
}

/** Gửi `soLuong` để phát vô danh, hoặc `khachHangIds` để phát đích danh. */
export interface PhatHanhInput {
  soLuong?: number;
  khachHangIds?: string[];
}

export interface MaListParams {
  page: number;
  pageSize: number;
  dotId?: string;
  trangThai?: TrangThaiMa;
  khachHangId?: string;
  search?: string;
}

export interface KiemMaInput {
  ma: string;
  khachHangId?: string;
  sanPhamId?: string;
  /** Tiền hàng chưa VAT mà voucher áp vào. */
  soTien: Vnd;
}

export interface SuDungInput extends KiemMaInput {
  hopDongId?: string;
  duyetPhaSan?: boolean;
}
