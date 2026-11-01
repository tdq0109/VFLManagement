import type { IsoDate } from '@/lib/api/types';
import type { Role } from '@/lib/auth/permissions';

/* Kiểu + khoá i18n của nhãn nhóm Nhân viên; đọc nhãn bằng
   t(NHAN_VIEN_STATUS_KHOA[s]).

   Chức vụ = vaiTro (cấp bậc: CTV, Nhân viên, Trưởng nhóm, Quản lý, Giám đốc…),
   quyết định quyền. Vị trí = viTri (công việc tại CLB: Sale, PT, CSKH…).

   Lương, nghỉ phép, phiếu lương, Pro Skill: xem nhanSuTypes.ts. */

export type NhanVienStatus = 'dang-lam' | 'nghi-phep' | 'da-nghi';

export const NHAN_VIEN_STATUS_KHOA: Record<NhanVienStatus, string> = {
  'dang-lam': 'nhanVien.trangThai.dang-lam',
  'nghi-phep': 'nhanVien.trangThai.nghi-phep',
  'da-nghi': 'nhanVien.trangThai.da-nghi',
};

export const NHAN_VIEN_STATUS_ORDER: NhanVienStatus[] = ['dang-lam', 'nghi-phep', 'da-nghi'];

export type GioiTinhNv = 'nam' | 'nu' | 'khac';

export const GIOI_TINH_NV_ORDER: GioiTinhNv[] = ['nam', 'nu', 'khac'];

/** Vị trí công việc đang giữ tại một CLB (Sale, PT, CSKH, Giáo viên…). Một
    người giữ được nhiều vị trí ở nhiều CLB. Khác "chức vụ" (vaiTro) — cấp bậc
    trong hệ thống, quyết định quyền. */
export interface ViTriCongViec {
  /** id của lần giao vị trí này. */
  id: string;
  viTriId: string;
  ma: string;
  ten: string;
  locationId: string;
  locationName?: string;
  /** Ngày bắt đầu giữ vị trí, 'YYYY-MM-DD'. */
  tuNgay?: IsoDate;
}

/** Một lựa chọn vị trí (job_roles). */
export interface LuaChonViTri {
  id: string;
  ma: string;
  ten: string;
}

/** Bộ phận (Sales, Vận hành, Kids Lab…). locationId trống = toàn công ty. */
export interface BoPhan {
  id: string;
  ten: string;
  locationId?: string;
  locationName?: string;
  dangDung: boolean;
  /** Số người đang làm thuộc bộ phận. */
  soNguoi: number;
}

/** GET /nhan-vien/danh-muc */
export interface DanhMucNhanVien {
  viTri: LuaChonViTri[];
  boPhan: BoPhan[];
}

export interface BoPhanInput {
  ten?: string;
  locationId?: string;
  dangDung?: boolean;
}

export type HanhDongHangLoat = 'chuyen-clb' | 'ngung' | 'kich-hoat';

export interface HangLoatInput {
  ids: string[];
  hanhDong: HanhDongHangLoat;
  /** Bắt buộc khi chuyen-clb. */
  locationId?: string;
}

export interface KetQuaHangLoat {
  thanhCong: number;
  boQua: { id: string; hoTen?: string; lyDo: string }[];
}

export interface NhanVien {
  id: string;
  maNhanVien: string;
  hoTen: string;
  soDienThoai: string;
  email: string;
  /** Mã vai trò — xem lib/auth/permissions.ts */
  vaiTro: string;
  locationId: string;
  locationName?: string;
  /** Cờ toàn hệ thống (đã tính: vai trò điều hành, cờ "mọi CLB" của vai trò, hoặc ngoại lệ của người này). */
  allLocations: boolean;
  /** V53 — ngoại lệ phạm vi CLB của riêng người này. Backend cũ không trả = theo vai trò. */
  phamViClb?: PhamViClb;
  /** V53 — vai trò hiện tại có bật "Làm việc ở mọi CLB" ở màn Vai trò & quyền. */
  vaiTroMoiClb?: boolean;
  trangThai: NhanVienStatus;
  ngayVaoLam: IsoDate;
  ghiChu?: string;
  gioiTinh?: GioiTinhNv;
  ngaySinh?: IsoDate;
  diaChi?: string;
  nguoiLienHeKhanCap?: string;
  sdtLienHeKhanCap?: string;
  /** Có khi đã nghỉ việc. */
  ngayNghiViec?: IsoDate;
  /** id tài khoản đăng nhập (khác id nhân viên) — để biết "đây là chính mình". */
  taiKhoanId?: string;
  viTri: ViTriCongViec[];
  /** Tên gọi / nick name hiện trên lịch. */
  bietDanh?: string;
  boPhanId?: string;
  boPhanTen?: string;
  /** Ngày OFF mặc định trong tuần: 0 = Chủ nhật, 1..6 = Thứ 2..Thứ 7. */
  ngayOffMacDinh?: number;
  coTaiKhoan: boolean;
  /** 4 số cuối CCCD — chỉ có khi người xem được xem thông tin bảo mật. */
  cccdCuoi4?: string;
  /** Người xem được xem / sửa lương + CCCD của người này. */
  xemDuocBaoMat: boolean;
}

export interface NhanVienListParams {
  page: number;
  pageSize: number;
  search?: string;
  vaiTro?: Role;
  trangThai?: NhanVienStatus;
  locationId?: string;
  /** id bộ phận, hoặc 'none' = chưa gán bộ phận. */
  boPhanId?: string;
}

/** Dữ liệu form thêm / sửa hồ sơ. Vai trò và cờ toàn hệ thống đổi qua endpoint
    riêng vì chúng chịu kiểm tra phân quyền chặt hơn. */
export interface NhanVienInput {
  hoTen: string;
  soDienThoai: string;
  email: string;
  locationId: string;
  ngayVaoLam?: string;
  ghiChu?: string;
  gioiTinh?: GioiTinhNv;
  ngaySinh?: string;
  diaChi?: string;
  nguoiLienHeKhanCap?: string;
  sdtLienHeKhanCap?: string;
  bietDanh?: string;
  boPhanId?: string;
  ngayOffMacDinh?: number;
  /** Không gửi = giữ nguyên, '' = xoá, còn lại = 12 số. Chỉ người được xem bảo mật. */
  cccd?: string;
}

/** Dữ liệu đổi vai trò — chiều 1 + chiều 3 của phân quyền. */
export interface DoiVaiTroInput {
  vaiTro: Role;
  /** Giữ cho backend cũ; backend mới ưu tiên `phamViClb`. */
  allLocations?: boolean;
  phamViClb?: PhamViClb;
}

/** V53 — phạm vi CLB của một nhân viên: theo cờ của vai trò, hoặc ngoại lệ mọi CLB / chỉ CLB được gán. */
export type PhamViClb = 'theo-vai-tro' | 'moi-clb' | 'clb-gan';
export const PHAM_VI_CLB: readonly PhamViClb[] = ['theo-vai-tro', 'moi-clb', 'clb-gan'];

/** Thay toàn bộ vị trí đang giữ bằng danh sách này. */
export interface DoiViTriInput {
  viTri: { viTriId: string; locationId: string }[];
}
