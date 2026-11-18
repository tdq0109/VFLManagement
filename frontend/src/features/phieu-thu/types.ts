/* Phiếu thu (PAY-22) và đối soát tháng (PAY-23) — SRS v2.2, sau demo 24/10/2026.
   Khớp PhieuThuViews.java của backend. */

export type PhuongThucPhieu = 'tien-mat' | 'chuyen-khoan' | 'the' | 'khac';
export type LoaiThanhToan = 'dat_coc' | 'thanh_toan_du' | 'thanh_toan_phan_thieu';
export type TrangThaiPhieu = 'da-xac-nhan' | 'cho-xac-nhan' | 'huy-mot-phan' | 'da-huy';
export type TrangThaiKhoan = 'da-xac-nhan' | 'cho-xac-nhan' | 'that-bai' | 'da-huy';

export interface ClbPhieu {
  id: string;
  ma: string;
  ten: string;
  diaChi: string | null;
  dienThoai: string | null;
}

export interface CongTyPhieu {
  ten: string;
  tenPhapLy: string | null;
  maSoThue: string | null;
  diaChi: string | null;
  dienThoai: string | null;
}

export interface DongPhieu {
  khoanThuId: string;
  soKhoanThu: string;
  hopDongId: string | null;
  maHopDong: string | null;
  khachHangId: string | null;
  khachHangTen: string | null;
  sanPham: string | null;
  nhom: 'hoi-vien' | 'pt' | 'khac';
  soTien: number;
  trangThai: TrangThaiKhoan;
  choDuyetHuy: boolean;
  doiSoat: 'khop' | 'lech' | null;
}

export interface PhieuThu {
  id: string;
  soPhieu: string;
  clb: ClbPhieu;
  congTy: CongTyPhieu;
  nguoiNopKhachId: string | null;
  nguoiNopTen: string;
  nguoiNopSdt: string | null;
  phuongThuc: PhuongThucPhieu;
  maGiaoDich: string | null;
  tongTien: number;
  loaiThanhToan: LoaiThanhToan;
  ghiChu: string | null;
  trangThai: TrangThaiPhieu;
  nguoiThuId: string;
  nguoiThuTen: string;
  lucThu: string;
  soLanIn: number;
  lanInCuoiLuc: string | null;
  lanInCuoiNguoi: string | null;
  banSao: boolean;
  dong: DongPhieu[];
  phiHoiVien: number;
  phiPt: number;
  phiKhac: number;
  tienTruocThue: number;
  tienThue: number;
  bangChu: string;
  loaiThe: string[];
  suaDuoc: boolean;
  /** Đã đính kèm ảnh bill chuyển khoản / quẹt thẻ. Xem bằng `phieuThuApi.anhBill`. */
  coAnhBill: boolean;
}

/** Số biên nhận BN-<mã CLB>-0001: số kế tiếp, và kết quả kiểm một số người thu gõ. */
export interface SoBienNhan {
  /** `BN-<mã CLB>-` — phần cố định ô nhập hiện sẵn. */
  tienTo: string;
  /** Số hệ thống cấp nếu để trống. */
  goiY: string;
  /** Số đã chuẩn hoá — null khi chưa gửi / sai mẫu. */
  so: string | null;
  /** Câu báo sai mẫu. */
  loi: string | null;
  trung: boolean;
  phieuTrungId: string | null;
  phieuTrungSo: string | null;
  phieuTrungNguoiNop: string | null;
  phieuTrungLuc: string | null;
}

export interface BoLocPhieu {
  locationId?: string;
  tuNgay?: string;
  denNgay?: string;
  phuongThuc?: string;
  trangThai?: string;
  q?: string;
  /** HH:mm — khung giờ trong mỗi ngày của khoảng ngày; từ > đến = qua nửa đêm. */
  tuGio?: string;
  denGio?: string;
  loaiThanhToan?: string;
  nguoiThuId?: string;
  soTienTu?: number;
  soTienDen?: number;
  /** Phân trang phía server (đếm từ 1); số dòng 20/50/100. */
  page?: number;
  pageSize?: number;
}

/** Một trang phiếu thu — dạng Paged + tổng tiền còn hiệu lực của MỌI phiếu khớp bộ lọc. */
export interface DanhSachPhieu {
  items: PhieuThu[];
  page: number;
  pageSize: number;
  total: number;
  totalPages: number;
  tongTien: number;
}

export interface HopDongConNo {
  hopDongId: string;
  maHopDong: string;
  khachHangId: string | null;
  khachHangTen: string | null;
  sdt: string | null;
  locationId: string;
  tongHopDong: number;
  daThu: number;
  conPhaiThu: number;
  sanPham: string[];
}

export interface LapPhieuInput {
  locationId: string;
  nguoiNopKhachId?: string;
  nguoiNopTen?: string;
  nguoiNopSdt?: string;
  phuongThuc: 'tien-mat' | 'chuyen-khoan' | 'the';
  maGiaoDich?: string;
  ghiChu?: string;
  dong: { hopDongId: string; soTien: number }[];
  idempotencyKey: string;
  /** Trống = hệ thống cấp số kế tiếp. */
  soBienNhan?: string;
  /** Ảnh bill, data URL (đã thu nhỏ). */
  anhBill?: string;
}

export interface SuaPhieuInput {
  nguoiNopTen?: string;
  nguoiNopSdt?: string;
  maGiaoDich?: string;
  ghiChu?: string;
}

/* ── Đối soát tháng ── */

export interface KhoanDoiSoat {
  khoanThuId: string;
  soKhoanThu: string;
  phieuThuId: string | null;
  soPhieuThu: string | null;
  huong: 'thu' | 'chi';
  maHopDong: string | null;
  khachHangTen: string | null;
  phuongThuc: PhuongThucPhieu;
  maGiaoDich: string | null;
  soTien: number;
  lucThu: string;
  nguoiThuTen: string | null;
  caThuNgan: string | null;
  doiSoat: 'khop' | 'lech' | null;
  doiSoatGhiChu: string | null;
  doiSoatNguoi: string | null;
  doiSoatLuc: string | null;
}

export interface TongPhuongThuc {
  phuongThuc: PhuongThucPhieu;
  thu: number;
  chi: number;
  thuan: number;
  soKhoan: number;
}

export interface CaTrongThang {
  caId: string;
  maCa: string;
  ngay: string;
  thuNgan: string;
  trangThai: 'dang-mo' | 'da-dong' | 'da-doi-soat';
  tienMat: number;
  chuyenKhoan: number;
  the: number;
  lechKet: number;
}

export interface BangThang {
  locationId: string;
  ky: string;
  daChot: boolean;
  chotLuc: string | null;
  chotBoi: string | null;
  chotGhiChu: string | null;
  soKhoan: number;
  soKhop: number;
  soLech: number;
  soChua: number;
  tong: TongPhuongThuc[];
  ca: CaTrongThang[];
  khoan: KhoanDoiSoat[];
}
