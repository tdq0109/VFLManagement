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
  ghiChu: string | null;
  nguon: string | null;
  createdAt: string | null;
  updatedAt: string | null;
  /** Backend cảnh báo trùng khi tạo — không chặn, vì hai người có thể chung SĐT. */
  canhBaoTrung: CanhBaoTrung[];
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
  ghiChu?: string;
}

export interface KhachHangListParams {
  page: number;
  pageSize: number;
  search?: string;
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
