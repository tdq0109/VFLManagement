import type { Vnd } from '@/lib/api';

/* Hình dạng JSON nhóm Tiền đợt C — khớp backend dto/tien/TienViews.java.
   id dạng chuỗi, tiền là số nguyên đồng, thời điểm ISO-8601 kèm offset +07:00. */

export type PhuongThucTien = 'tien-mat' | 'chuyen-khoan' | 'the' | 'khac';

/* ── Biên nhận (PAY-08) ── */

export interface MucThue {
  thueSuat: number;
  tienTruocThue: Vnd;
  tienThue: Vnd;
}

export interface BienNhan {
  id: string;
  soBienNhan: string;
  phieuThuId: string;
  soPhieuThu: string;
  orderId: string;
  maDon: string;
  hopDongId?: string | null;
  maHopDong?: string | null;
  clb: { id: string; ma: string; ten: string; diaChi?: string | null; dienThoai?: string | null };
  congTy: {
    ten: string;
    tenPhapLy?: string | null;
    maSoThue?: string | null;
    diaChi?: string | null;
    dienThoai?: string | null;
  };
  nguoiTraId?: string | null;
  nguoiTraTen: string;
  soTien: Vnd;
  tienTruocThue: Vnd;
  tienThue: Vnd;
  thue: MucThue[];
  noiDung: string[];
  phuongThuc: PhuongThucTien;
  maGiaoDich?: string | null;
  nguoiThuId: string;
  nguoiThuTen: string;
  lucThu: string;
  lucLap: string;
  soLanIn: number;
  /** Lần in gần nhất là in lại — trang in ghi "BẢN SAO". */
  banSao: boolean;
  lanInCuoiLuc?: string | null;
  lanInCuoiNguoi?: string | null;
  daHuy: boolean;
  /* 03/11 — mẫu biên nhận The A. */
  sdt?: string | null;
  /** Người bán của đơn; null thì in người thu. */
  nhanVienTen?: string | null;
  loaiThanhToan?: 'dat-coc' | 'du' | 'phan-thieu' | null;
  phiHoiVien?: Vnd;
  phiPt?: Vnd;
  phiKhac?: Vnd;
}

/* ── Công nợ (PAY-12) ── */

export type TinhTrangCongNo = 'khong-tinh' | 'chua-thu' | 'thu-mot-phan' | 'da-thu-du';

export interface CongNoDon {
  orderId: string;
  maDon: string;
  hopDongId?: string | null;
  maHopDong?: string | null;
  locationId: string;
  locationName: string;
  phaiTra: Vnd;
  giamCongNo: Vnd;
  daThu: Vnd;
  hoanThuNham: Vnd;
  hoanHuyGoi: Vnd;
  choXacMinh: Vnd;
  thuThuan: Vnd;
  /** Âm = thu vượt (lỗi dữ liệu cần đối soát). */
  conPhaiTra: Vnd;
  /** Còn lập phiếu thu được = còn phải trả − đang chờ xác minh. */
  conThuDuoc: Vnd;
  tinhTrang: TinhTrangCongNo;
}

export interface CongNoKhach {
  khachHangId: string;
  tongPhaiTra: Vnd;
  tongDaThu: Vnd;
  tongConPhaiTra: Vnd;
  tongChoXacMinh: Vnd;
  don: CongNoDon[];
}

/* ── Hoàn tiền (PAY-09, PAY-19) ── */

export type TrangThaiHoan = 'cho-duyet' | 'cho-bdh-duyet' | 'da-duyet' | 'da-chi' | 'tu-choi' | 'da-huy';
export type LocTrangThaiHoan = TrangThaiHoan | 'dang-mo' | 'tat-ca';
export type HanhDongHoan = 'duyet' | 'tu-choi' | 'rut' | 'chi';

export interface NguoiLuc {
  id: string;
  ten: string;
  luc?: string | null;
}

export interface YeuCauHoan {
  id: string;
  orderId: string;
  maDon: string;
  hopDongId?: string | null;
  maHopDong?: string | null;
  khachTen: string;
  locationId: string;
  locationName: string;
  phieuThuGoc: { id: string; so: string; soTien: Vnd; phuongThuc: PhuongThucTien };
  lyDo: 'huy-goi' | 'thu-nham' | 'tra-thua';
  changeRequestId?: string | null;
  membershipId?: string | null;
  soTien: Vnd;
  phuongThuc: PhuongThucTien;
  ghiChu: string;
  trangThai: TrangThaiHoan;
  canBdh: boolean;
  nguoiLap: NguoiLuc;
  ktt?: NguoiLuc | null;
  bdh?: NguoiLuc | null;
  nguoiTuChoi?: NguoiLuc | null;
  ghiChuQuyet?: string | null;
  nguoiChi?: NguoiLuc | null;
  phieuChi?: { id: string; so: string } | null;
  maGiaoDich?: string | null;
  taiKhoanNhan?: string | null;
  luc: string;
  hanhDong: HanhDongHoan[];
}

export interface PhieuThuHoanDuoc {
  id: string;
  so: string;
  soTien: Vnd;
  phuongThuc: PhuongThucTien;
  luc: string;
  daHoan: Vnd;
  dangChoHoan: Vnd;
  conHoanDuoc: Vnd;
}

export interface LapYeuCauHoanInput {
  orderId: string;
  phieuThuGocId: string;
  lyDo: 'huy-goi' | 'thu-nham';
  changeRequestId?: string;
  membershipId?: string;
  soTien: number;
  phuongThuc?: PhuongThucTien;
  ghiChu?: string;
  idempotencyKey: string;
}

export interface ChiHoanInput {
  phuongThuc?: PhuongThucTien;
  maGiaoDich?: string;
  taiKhoanNhan?: string;
  chuKyKhach?: string;
}

export interface BoLocHoan {
  locationId?: string;
  trangThai: LocTrangThaiHoan;
  orderId?: string;
  changeRequestId?: string;
  /** Phân trang phía server (đếm từ 1); số dòng 20/50/100. */
  page?: number;
  pageSize?: number;
}

export const TRANG_THAI_HOAN_TONE: Record<TrangThaiHoan, 'default' | 'ok' | 'warn' | 'bad'> = {
  'cho-duyet': 'warn',
  'cho-bdh-duyet': 'warn',
  'da-duyet': 'default',
  'da-chi': 'ok',
  'tu-choi': 'bad',
  'da-huy': 'default',
};

export const TINH_TRANG_CONG_NO_TONE: Record<TinhTrangCongNo, 'default' | 'ok' | 'warn' | 'bad'> = {
  'khong-tinh': 'default',
  'chua-thu': 'bad',
  'thu-mot-phan': 'warn',
  'da-thu-du': 'ok',
};
