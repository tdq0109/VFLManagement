import type { IsoDate } from '@/lib/api/types';

/* Kiểu của nhóm Khách hàng.

   Khách hàng KHÁC hội viên. Khách hàng là một người trong hệ thống; hội viên là
   hồ sơ tập luyện của người đó. Một khách hàng có thể chưa từng là hội viên, và
   hội viên nào cũng trỏ về đúng một khách hàng. */

export interface KhachHang {
  id: string;
  maKhachHang: string;
  hoTen: string;
  soDienThoai: string | null;
  email: string | null;
  gioiTinh: string | null;
  ngaySinh: IsoDate | null;
  diaChi: string | null;
  /** Người liên hệ khẩn cấp — in lên Bên B của hợp đồng. */
  lienHeKhanCap: string | null;
  sdtKhanCap: string | null;
  /** 4 số cuối CCCD; null = chưa có. */
  cccdCuoi4: string | null;
  ngayCapCccd: IsoDate | null;
  ghiChu: string | null;
  nguon: string | null;
  createdAt: string | null;
  updatedAt: string | null;
  /** Backend cảnh báo trùng khi tạo — không chặn, vì hai người có thể chung SĐT. */
  canhBaoTrung: CanhBaoTrung[];
  /** SYS-11: hồ sơ đã ngừng dùng (archived). */
  ngungDung: boolean;
  /** SYS-06: lần sửa vừa rồi tạo yêu cầu đổi họ tên chờ duyệt (NAME_LOCKED_NEEDS_APPROVAL). */
  ketQuaDoiTen: string | null;
}

export interface CanhBaoTrung {
  customerId: string;
  maKhachHang: string;
  hoTen: string;
  soDienThoai: string | null;
  truongTrung: string;
}

export interface KhachHangInput {
  /** CLB tiếp nhận — bắt buộc khi TẠO (backend: branchId), bỏ qua khi sửa. */
  locationId?: string;
  hoTen: string;
  soDienThoai: string;
  email?: string;
  gioiTinh?: string;
  ngaySinh?: string;
  diaChi?: string;
  /** Chỉ khi sửa. Chuỗi rỗng = xoá. */
  lienHeKhanCap?: string;
  sdtKhanCap?: string;
  /** Chỉ khi sửa. Bỏ trống = giữ nguyên CCCD đang lưu. */
  cccd?: string;
  /** Chỉ khi sửa. yyyy-MM-dd; chuỗi rỗng = xoá. */
  ngayCapCccd?: string;
  ghiChu?: string;
  /** SYS-06 (sửa): bắt buộc khi đổi SĐT / ngày sinh / email / địa chỉ đang có, hoặc họ tên đã khoá. */
  lyDo?: string;
  /** SYS-01 (tạo): SĐT trùng hồ sơ khác và người tạo xác nhận là người khác. */
  nguoiKhac?: boolean;
  lyDoNguoiKhac?: string;
}

export interface KhachHangListParams {
  page: number;
  pageSize: number;
  search?: string;
  /** CLB đang chọn trên thanh trên (bỏ trống = mọi CLB trong phạm vi). */
  clbId?: string;
  hoiVien?: 'co' | 'chua';
  nguonId?: string;
  sdt?: 'co' | 'thieu';
  taoTu?: string;
  taoDen?: string;
}

/** Gói mà khách hàng đang giữ — rút gọn, chỉ đủ cho màn chi tiết khách hàng. */
export interface GoiCuaKhachHang {
  id: string;
  maGoi: string | null;
  tenGoi: string | null;
  trangThai: string | null;
  hieuLucTu: string | null;
  hieuLucDen: string | null;
}

/* ---------- Hồ sơ khách theo SRS v1.0 (SYS-01/06/07/08/10/11) ---------- */

/** Một hồ sơ khớp khi dò trùng / tra cứu. daChe = ngoài phạm vi: chỉ họ tên + SĐT che, không có id. */
export interface KhachTimThay {
  id?: string;
  maKhach?: string;
  hoTen: string;
  soDienThoai?: string;
  daChe: boolean;
  ngungDung: boolean;
}

export interface KhachRutGon {
  id: string;
  maKhach: string;
  hoTen: string;
}

export interface YeuCauDoiTen {
  id: string;
  khachHangId: string;
  maKhach?: string;
  hoTenCu?: string;
  hoTenMoi: string;
  lyDo: string;
  trangThai: 'pending' | 'approved' | 'rejected' | 'cancelled';
  nguoiYeuCau?: string;
  yeuCauLuc: string;
  nguoiDuyet?: string;
  duyetLuc?: string;
  ghiChuDuyet?: string;
}

export type LoaiDongY = 'data_processing' | 'marketing';

export interface TrangThaiDongY {
  dongY: boolean;
  luc?: string;
  nguoiGhi?: string;
}

export interface DongDongY {
  id: string;
  loai: LoaiDongY;
  dongY: boolean;
  mucDich?: string;
  nguon?: string;
  ghiChu?: string;
  nguoiGhi?: string;
  luc: string;
}

export interface GiamHo {
  /** Set when the guardian is a linked customer profile; absent for details typed on this profile (V93). */
  id?: string;
  maKhach?: string;
  hoTen: string;
  soDienThoai?: string;
  quanHe?: string;
  /** Last 4 characters of the typed guardian ID / passport number. */
  cccdCuoi4?: string;
}

export interface NgungDung {
  luc: string;
  lyDo?: string;
  nguoi?: string;
  giuLai?: KhachRutGon;
}

export interface HoSoSrs {
  khoaTen: boolean;
  yeuCauDoiTenDangCho?: YeuCauDoiTen;
  duyetDoiTenDuoc: boolean;
  ngungDungDuoc: boolean;
  dongYDuLieu?: TrangThaiDongY;
  dongYTiepThi?: TrangThaiDongY;
  lichSuDongY: DongDongY[];
  tuoi?: number;
  canGiamHo: boolean;
  giamHo?: GiamHo;
  duocGiamHo: KhachRutGon[];
  ngungDung?: NgungDung;
}

export interface GhiDongYInput {
  loai: LoaiDongY;
  dongY: boolean;
  mucDich?: string;
  ghiChu?: string;
}

export interface GanGiamHoInput {
  /** Link a customer profile as guardian. Empty with no hoTen = remove the guardian. */
  nguoiGiamHoId?: string;
  quanHe?: string;
  /** Guardian typed on this profile (18/12/2026). cccd blank keeps the stored number. */
  hoTen?: string;
  soDienThoai?: string;
  cccd?: string;
}

export interface NgungDungInput {
  giuLaiId: string;
  lyDo: string;
}

export interface DuyetDoiTenInput {
  dongY: boolean;
  ghiChu?: string;
}

/** Mã lỗi SRS backend trả trong ProblemDetails.code. */
export const MA_TRUNG_SDT = 'DUPLICATE_PHONE_WARNING';
export const MA_KHOA_TEN = 'NAME_LOCKED_NEEDS_APPROVAL';
