/* "Tài khoản của tôi" — khớp `TaiKhoanCuaToiViews` (backend /api/v1/tai-khoan-cua-toi). */

export interface VaiTroCuaToi {
  ma: string;
  ten: string;
}

export interface VaiTroTaiClbCuaToi {
  locationId: string;
  locationTen: string;
  vaiTro: VaiTroCuaToi[];
}

export interface TaiKhoanCuaToi {
  id: string;
  dangNhap: string;
  hoTen?: string | null;
  email?: string | null;
  soDienThoai?: string | null;
  maNhanVien?: string | null;
  doanhNghiep?: string | null;
  maDoanhNghiep?: string | null;
  /** ISO-8601 */
  dangNhapGanNhat?: string | null;
  taoLuc?: string | null;
  vaiTroCongTy: VaiTroCuaToi[];
  vaiTroTheoClb: VaiTroTaiClbCuaToi[];
}

export interface DoiMatKhauInput {
  matKhauCu: string;
  matKhauMoi: string;
}

/** Cùng luật với backend (`@Size(min = 8, max = 128)`). */
export const MAT_KHAU_TOI_THIEU = 8;
export const MAT_KHAU_TOI_DA = 128;
