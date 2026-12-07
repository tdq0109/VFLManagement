import { api } from '@/lib/api';
import type { GioMoCua } from '@/features/nhan-vien/xepCa';

/* Quản lý CLB (SRS SYS-02, màn số 2) — khớp VLF_CRM_Backend/.../dto/admin/ClbViews.java
   (ClbController, /api/v1/clb). Giờ hoạt động lưu qua /v1/nhan-su/xep-ca/gio-mo-cua. */

export interface ClbDong {
  id: string;
  ma: string;
  ten: string;
  diaChi?: string;
  dienThoai?: string;
  muiGio: string;
  hoatDong: boolean;
  soNhanVien: number;
  /** Tài khoản có vai trò ở CLB (phạm vi truy cập). */
  soTaiKhoan: number;
  /** 7 = đã khai đủ giờ hoạt động. */
  soNgayKhaiGio: number;
  soGoiKhaDung: number;
  coTaiKhoanNhan: boolean;
  /** Club position for phone punches; absent = not set. */
  latitude?: number;
  longitude?: number;
  /** Phone punches are accepted within this distance, metres. */
  punchRadiusMeters: number;
}

export interface ClbChiTiet {
  clb: ClbDong;
  nganHang?: { bin: string; soTaiKhoan: string; tenTaiKhoan: string };
  gioMoCua: GioMoCua[];
  goi: { productVersionId: string; maSanPham: string; tenSanPham: string; loai?: string; phienBan: number; dangBan: boolean }[];
  taiKhoan: { userId: string; login: string; vaiTro: string; hoatDong: boolean }[];
}

export interface TaoClbInput {
  ma: string;
  ten: string;
  diaChi?: string;
  dienThoai?: string;
  muiGio?: string;
}

/** Ngân hàng: cả ba undefined = giữ; cả ba '' = xoá. */
export interface SuaClbInput {
  ten?: string;
  diaChi?: string;
  dienThoai?: string;
  muiGio?: string;
  hoatDong?: boolean;
  nganHangBin?: string;
  soTaiKhoan?: string;
  tenTaiKhoan?: string;
  /** Position: send both to set it. */
  latitude?: number;
  longitude?: number;
  /** 20–5000 m. */
  punchRadiusMeters?: number;
}

const BASE = '/v1/clb';

export const clbApi = {
  danhSach: (): Promise<ClbDong[]> => api.get(BASE),
  chiTiet: (id: string): Promise<ClbChiTiet> => api.get(`${BASE}/${id}`),
  tao: (input: TaoClbInput): Promise<ClbChiTiet> => api.post(BASE, input),
  sua: (id: string, input: SuaClbInput): Promise<ClbChiTiet> => api.put(`${BASE}/${id}`, input),
};
