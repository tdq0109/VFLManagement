/* Lớp nhóm (CLS-01…03, SRS v2.2). Khớp LopNhomViews.java. */

export interface DanhMucLop {
  id: string;
  ten: string;
  dangDung: boolean;
}

export interface Studio {
  id: string;
  ma: string;
  ten: string;
  sucChua: number;
  locationId: string;
  dangDung: boolean;
}

export interface HlvLop {
  id: string;
  hoTen: string;
}

export type TrangThaiLop = 'sap-dien-ra' | 'dang-dien-ra' | 'da-ket-thuc' | 'ngung';

export interface Lop {
  id: string;
  ten: string;
  danhMucId: string | null;
  danhMucTen: string | null;
  locationId: string;
  locationTen: string;
  hlvId: string | null;
  hlvTen: string | null;
  studioId: string | null;
  studioTen: string | null;
  siSoToiDa: number;
  soDangKy: number;
  batDau: string;
  ketThuc: string | null;
  gioBatDau: string;
  thoiLuongPhut: number;
  /** 1 = Thứ Hai … 7 = Chủ nhật */
  thu: number[];
  trangThai: TrangThaiLop;
  ghiChu: string | null;
  soBuoi: number;
  soBuoiConLai: number;
  /** Hội viên tự huỷ đăng ký muộn nhất trước giờ học bao nhiêu phút. */
  hanHuyPhut: number;
}

export interface LuuLopInput {
  ten: string;
  danhMucId: string;
  locationId: string;
  hlvId: string;
  studioId: string;
  siSoToiDa: number;
  batDau: string;
  ketThuc: string;
  gioBatDau: string;
  thoiLuongPhut: number;
  thu: number[];
  ghiChu?: string;
  hanHuyPhut?: number;
}

export interface BuoiLop {
  id: string;
  lopId: string | null;
  ten: string;
  danhMucTen: string | null;
  batDau: string;
  ketThuc: string;
  hlvId: string | null;
  hlvTen: string | null;
  studioId: string | null;
  studioTen: string | null;
  locationId: string;
  trangThai: 'scheduled' | 'in_progress' | 'completed' | 'cancelled';
  siSoToiDa: number;
  soDangKy: number;
  lyDoHuy: string | null;
}

export interface DangKyLop {
  id: string;
  lopId: string;
  khachId: string;
  khachTen: string;
  soDienThoai: string | null;
  maKhach: string | null;
  maGoi: string | null;
  goiHetHan: string | null;
  trangThai: 'registered' | 'cancelled';
  dangKyLuc: string;
  nguoiDangKy: string | null;
  huyLuc: string | null;
  lyDoHuy: string | null;
  /** Trống = đăng ký cả khoá. */
  buoiId?: string | null;
}

export interface HoiVienChon {
  khachId: string;
  hoTen: string;
  soDienThoai: string | null;
  maKhach: string | null;
  maGoi: string | null;
  tenGoi: string | null;
  hetHan: string | null;
}

/** Bộ lọc danh sách lớp; phân trang phía server (đếm từ 1, số dòng 20/50/100). */
export interface BoLocLop {
  locationId?: string;
  danhMucId?: string;
  trangThai?: string;
  q?: string;
  page?: number;
  pageSize?: number;
}
