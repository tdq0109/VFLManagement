/* Hợp đồng API màn Quản trị doanh nghiệp — khớp TenantAdminViews.java.
   Id dạng chuỗi, thời gian ISO-8601. Field null có thể vắng mặt. */

export type TrangThaiTenant = 'active' | 'suspended';

export interface SoLieuTenant {
  clb: number;
  taiKhoan: number;
  nhanVien: number;
  khach: number;
  lead: number;
  donHang: number;
  sanPham: number;
}

export interface TenantTomTat {
  id: string;
  ma: string;
  ten: string;
  trangThai: TrangThaiTenant;
  /** Tenant sở hữu nền tảng (dữ liệu dev) — không tạm ngưng / xoá được. */
  nenTang: boolean;
  dungThu: boolean;
  dungThuDen?: string | null;
  /** Dùng thử đã quá hạn — không đăng nhập được. */
  hetHan: boolean;
  taoLuc: string;
  hoatDongGanNhat?: string | null;
  soLieu: SoLieuTenant;
}

export interface ClbTenant {
  id: string;
  ma: string;
  ten: string;
  diaChi?: string | null;
  dienThoai?: string | null;
  dangDung: boolean;
}

export interface TaiKhoanQuanTri {
  id: string;
  dangNhap: string;
  hoTen?: string | null;
  dangDung: boolean;
  dangNhapGanNhat?: string | null;
}

export interface TenantChiTiet extends TenantTomTat {
  muiGio: string;
  tienTe: string;
  ghiChu?: string | null;
  clb: ClbTenant[];
  quanTri: TaiKhoanQuanTri[];
}

/* ───────── lệnh ───────── */

export interface ClbInput {
  ma: string;
  ten: string;
  diaChi?: string;
  dienThoai?: string;
}

export interface TaoTenantInput {
  ma: string;
  ten: string;
  muiGio?: string;
  tienTe?: string;
  dungThu: boolean;
  soNgayDungThu?: number;
  ghiChu?: string;
  clb: ClbInput[];
  quanTri: { hoTen: string; email: string; dienThoai?: string; matKhau: string };
  saoChep: { caiDat: boolean; sanPham: boolean };
}

export interface SuaTenantInput {
  ten: string;
  ghiChu?: string;
  dungThu: boolean;
  /** YYYY-MM-DD, hết ngày đó. */
  dungThuDen?: string;
}

export interface KetQuaXoa {
  tongDong: number;
  theoBang: Record<string, number>;
}

/** Trạng thái hiển thị gộp: hết hạn dùng thử đứng trước tạm ngưng. */
export type TinhTrang = 'hoat-dong' | 'tam-ngung' | 'het-han';

export function tinhTrang(t: Pick<TenantTomTat, 'trangThai' | 'hetHan'>): TinhTrang {
  if (t.trangThai === 'suspended') return 'tam-ngung';
  return t.hetHan ? 'het-han' : 'hoat-dong';
}

/** Số ngày dùng thử còn lại (làm tròn lên); null = không giới hạn. */
export function ngayConLai(dungThuDen: string | null | undefined, now = Date.now()): number | null {
  if (!dungThuDen) return null;
  return Math.ceil((Date.parse(dungThuDen) - now) / 86_400_000);
}

/** Một trang doanh nghiệp + số doanh nghiệp theo từng bộ lọc nhanh trên toàn bộ danh sách. */
export interface DanhSachTenant {
  items: TenantTomTat[];
  page: number;
  pageSize: number;
  total: number;
  totalPages: number;
  dem: Record<'tat-ca' | 'dung-thu' | 'hoat-dong' | 'dung', number>;
}

export interface BoLocTenant {
  q?: string;
  loc?: string;
  page?: number;
  pageSize?: number;
}
