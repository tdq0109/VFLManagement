/* Kiểu dữ liệu màn Nhân sự ngoài danh bạ — khớp NhanSuViews.java
   (/api/v1/nhan-su). Tiền là số nguyên VND, ngày 'YYYY-MM-DD', tháng 'YYYY-MM'. */

/** Người trong một dòng báo cáo. */
export interface NguoiRutGon {
  id: string;
  maNhanVien: string;
  hoTen: string;
  bietDanh?: string;
  vaiTro: string;
  locationId: string;
  locationName?: string;
}

/* ───────── Cài đặt HR ───────── */

export interface GiaTheoHang {
  lop60?: number | null;
  sgt?: number | null;
}

export interface LoaiHlv {
  ma: string;
  ten: string;
  chuyenSau: string[];
}

export type HangHlv = 'Junior' | 'Senior' | 'Master';
export const HANG_HLV: readonly HangHlv[] = ['Junior', 'Senior', 'Master'];

export interface CaiDatHr {
  mucDongBhNhanVien: number;
  mucDongBhQuanLy: number;
  tyLeDnDong: number;
  tyLeNldDong: number;
  /** Chức vụ → % hoa hồng trên doanh số đã xác minh. */
  hoaHongTheoVaiTro: Record<string, number>;
  giaTheoHang: Record<HangHlv, GiaTheoHang>;
  loaiHlv: LoaiHlv[];
  suaDuoc: boolean;
}

export interface CaiDatHrInput {
  mucDongBhNhanVien?: number;
  mucDongBhQuanLy?: number;
  hoaHongTheoVaiTro?: Record<string, number>;
  giaTheoHang?: Record<string, GiaTheoHang>;
  loaiHlv?: LoaiHlv[];
}

/* ───────── Lương một người ───────── */

export interface MocLuong {
  tuNgay: string;
  denNgay?: string;
  luongTong: number;
}

export interface LuongNhanVien {
  /** Lương tổng P1+P2 / tháng đang hiệu lực. Chưa đặt = undefined. */
  luongTong?: number;
  p1: number;
  p2: number;
  dongBh: boolean;
  dnDong: number;
  nldDong: number;
  lichSu: MocLuong[];
  suaDuoc: boolean;
}

export interface LuongInput {
  luongTong: number;
  tuNgay?: string;
}

/* ───────── Nghỉ phép / OFF / công bù ───────── */

export type LoaiNghi = 'weekly_off' | 'annual_paid' | 'personal_paid' | 'unpaid' | 'sick_bhxh';
export const LOAI_PHEP: readonly Exclude<LoaiNghi, 'weekly_off'>[] = [
  'annual_paid',
  'personal_paid',
  'unpaid',
  'sick_bhxh',
];

export type TrangThaiDon = 'requested' | 'approved' | 'rejected' | 'cancelled';
export const TRANG_THAI_DON: readonly TrangThaiDon[] = ['requested', 'approved', 'rejected', 'cancelled'];

/** V71: full day, or the morning / afternoon of a one-day request (0.5 day). */
export type DayPart = 'full' | 'morning' | 'afternoon';

export interface DonNghi {
  id: string;
  nhanVien: NguoiRutGon;
  loai: LoaiNghi;
  tuNgay: string;
  denNgay: string;
  soNgay: number;
  coLuong: boolean;
  trangThai: TrangThaiDon;
  lyDo?: string;
  nguoiTao?: string;
  taoLuc: string;
  nguoiDuyet?: string;
  duyetLuc?: string;
  ghiChuDuyet?: string;
  duyetDuoc: boolean;
  huyDuoc: boolean;
  dayPart?: DayPart;
}

export interface DonNghiParams {
  nhanVienId?: string;
  tuNgay?: string;
  denNgay?: string;
  trangThai?: TrangThaiDon;
  locationId?: string;
}

export interface DangKyOffInput {
  /** Bỏ trống = chính mình. */
  nhanVienId?: string;
  ngay: string[];
}

export interface KetQuaDangKyOff {
  daGui: DonNghi[];
  loi: { ngay: string; lyDo: string }[];
}

export interface DonPhepInput {
  nhanVienId?: string;
  loai: Exclude<LoaiNghi, 'weekly_off'>;
  tuNgay: string;
  denNgay: string;
  lyDo?: string;
  dayPart?: DayPart;
}

export interface QuyetDinhInput {
  quyetDinh: 'duyet' | 'tu-choi';
  ghiChu?: string;
}

export interface SoDuNghi {
  phepNamTong: number;
  phepNamDaDung: number;
  phepNamConLai: number;
  congBu: number;
}

export type LoaiCongBu = 'earn_worked_off' | 'earn_makeup' | 'use_advance' | 'use_redeem';
export const LOAI_CONG_BU: readonly LoaiCongBu[] = ['earn_worked_off', 'earn_makeup', 'use_advance', 'use_redeem'];

export interface DongCongBu {
  id: string;
  ngay: string;
  loai: LoaiCongBu;
  giaTri: number;
  ghiChu?: string;
  nguoiGhi?: string;
  ghiLuc: string;
}

export interface SoDuCongBu {
  nhanVien: NguoiRutGon;
  soDu: number;
}

export interface SoCongBu {
  nhanVien: NguoiRutGon;
  soDu: number;
  dong: DongCongBu[];
}

export interface CongBuInput {
  nhanVienId: string;
  ngay: string;
  loai: LoaiCongBu;
  ghiChu?: string;
}

/* ───────── Bảng lương ───────── */

export interface DongBhxh {
  nhanVien: NguoiRutGon;
  p1: number;
  p2: number;
  luongTong: number;
  dnDong: number;
  nldDong: number;
  tongNop: number;
}

export interface BangBhxh {
  tyLeDn: number;
  tyLeNld: number;
  dong: DongBhxh[];
  tongP1: number;
  tongDn: number;
  tongNld: number;
}

export interface DongLuongCoBan {
  nhanVien: NguoiRutGon;
  luongTong: number;
  congChuan: number;
  congThucTe: number;
  phepCoLuong: number;
  khongLuong: number;
  phepNamConLai: number;
  /** Chưa có chấm công — công thực tế ước theo lịch OFF & đơn nghỉ. */
  uocTinh: boolean;
  chiPhiLuong: number;
}

export interface BangLuongCoBan {
  thang: string;
  soNgayThang: number;
  dong: DongLuongCoBan[];
  tongLuong: number;
  tongChiPhi: number;
}

export interface DongHoaHong {
  nhanVien: NguoiRutGon;
  doanhSoXacMinh: number;
  chiTieu?: number;
  phanTramDat?: number;
  tyLeHoaHong: number;
  hoaHongBan: number;
  buoiLop: number;
  buoiSgt: number;
  luongDay: number;
  luongThucTe: number;
  tongNhan: number;
}

export interface BangHoaHong {
  thang: string;
  dong: DongHoaHong[];
  tongDoanhSo: number;
  tongHoaHong: number;
  tongLuongDay: number;
  tongNhan: number;
}

export interface DongHlv {
  nhanVien: NguoiRutGon;
  hang?: HangHlv;
  monDay: string[];
  donGiaLop?: number;
  donGiaSgt?: number;
  buoiLop: number;
  buoiSgt: number;
  thanhTien: number;
  suaDuoc: boolean;
}

export type LyDoKhongTinh = 'chua-gan-hlv' | 'chua-co-nguoi' | 'chua-co-don-gia';

export interface BuoiDay {
  id: string;
  batDau: string;
  ten: string;
  loai: 'lop' | 'sgt';
  phut: number;
  hlvId?: string;
  hlvTen?: string;
  soNguoi: number;
  heSo: number;
  luongBuoi: number;
  lyDoKhong?: LyDoKhongTinh;
}

export interface BangLuongLop {
  thang: string;
  heSoThoiLuong: Record<string, number>;
  hlv: DongHlv[];
  buoi: BuoiDay[];
  tongThanhTien: number;
}

export interface DonGiaInput {
  donGiaLop?: number | null;
  donGiaSgt?: number | null;
}

export interface LuongParams {
  thang?: string;
  locationId?: string;
}

/* ───────── Phiếu lương ───────── */

export type NhomDongPhieu = 'P1' | 'P2' | 'P3_LOP' | 'P3_DV' | 'P3_BAN' | 'BAOHIEM' | 'KHAC';
export const NHOM_DONG_PHIEU: readonly NhomDongPhieu[] = ['P1', 'P2', 'P3_LOP', 'P3_DV', 'P3_BAN', 'BAOHIEM', 'KHAC'];

export interface DongPhieu {
  id?: string;
  nhom: NhomDongPhieu;
  noiDung: string;
  soLuong: number;
  donGia: number;
  thanhTien: number;
}

export interface PhieuLuong {
  id: string;
  nhanVien: NguoiRutGon;
  ky: string;
  thucNhan: number;
  trangThai: 'draft' | 'issued';
  phatHanhLuc?: string;
  nguoiPhatHanh?: string;
  daXemLuc?: string;
  ghiChu?: string;
  /** Có ở chi tiết; danh sách không trả. */
  dong?: DongPhieu[];
}

export interface DanhSachPhieu {
  ky: string;
  phieu: PhieuLuong[];
  quyen: { suaDuoc: boolean; phatHanhDuoc: boolean };
}

export interface PhieuLuongInput {
  nhanVienId: string;
  ky: string;
  ghiChu?: string;
  dong: { nhom: NhomDongPhieu; noiDung: string; soLuong: number; donGia: number }[];
}

/* ───────── Pro Skill ───────── */

export interface BangCap {
  ten?: string;
  toChuc?: string;
  nam?: string;
  fileUrl?: string;
}

/** One past workplace (S-26). Empty `toYear` = still there. */
export interface Experience {
  place?: string;
  role?: string;
  fromYear?: string;
  toYear?: string;
}

export interface GioiThieu {
  chucDanh?: string;
  namKinhNghiem?: string;
  ngonNgu?: string;
  soThich?: string;
  trietLy?: string;
  thanhTich?: string[];
  experience?: Experience[];
}

export interface ProSkill {
  nhanVien: NguoiRutGon;
  anhUrl?: string;
  loaiHlv: string[];
  chuyenSau: string[];
  bangCap: BangCap[];
  gioiThieu?: GioiThieu;
  hang?: HangHlv;
  capNhatLuc?: string;
  suaDuoc: boolean;
  xepHangDuoc: boolean;
}

export interface DanhSachProSkill {
  loaiHlv: LoaiHlv[];
  hoSo: ProSkill[];
  chuaCo: NguoiRutGon[];
  themDuoc: boolean;
}

export interface ProSkillInput {
  anhUrl?: string;
  loaiHlv: string[];
  chuyenSau: string[];
  bangCap: BangCap[];
  gioiThieu?: GioiThieu;
  hang?: HangHlv | '';
  bietDanh?: string;
}
