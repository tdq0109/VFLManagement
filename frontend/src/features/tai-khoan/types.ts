/* Kiểu của nhóm Tài khoản — khớp `crm/.../dto/admin/TaiKhoanViews.java`.

   TÀI KHOẢN ≠ NHÂN VIÊN. Màn Nhân viên (`features/nhan-vien`) quản lý hồ sơ con
   người; màn này quản lý LỐI VÀO hệ thống: một dòng `users` với tên đăng nhập,
   mật khẩu băm, cờ hoạt động và các vai trò gắn vào nó.

   Hai thứ đó không phải một: có nhân viên không bao giờ đăng nhập (HLV thời vụ),
   và có tài khoản không gắn nhân viên nào (tài khoản tích hợp, tài khoản quầy
   dùng chung). Vì thế `nhanVienId` để trống được, và `vaiTro` ở đây là vai trò
   THẬT trong `app_roles` chứ không phải chuỗi `Role` của lib/auth/permissions —
   mỗi đơn vị tự đặt bộ vai trò của mình. */

export interface VaiTroTaiKhoan {
  id: string;
  /** `app_roles.code` — thứ JWT mang đi, ví dụ ADMIN, DIRECTOR. */
  ma: string;
  ten: string;
}

/** Vai trò gắn tại MỘT CLB. Quyền ở CLB A không có hiệu lực ở CLB B. */
export interface VaiTroTaiKhoanClb {
  locationId: string;
  locationName: string;
  vaiTro: VaiTroTaiKhoan[];
}

export interface TaiKhoan {
  id: string;
  dangNhap: string;
  dangHoatDong: boolean;
  nhanVienId?: string;
  nhanVienMa?: string;
  nhanVienTen?: string;
  email?: string;
  /** CLB nhà của nhân viên. KHÔNG phải phạm vi quyền — phạm vi nằm ở vaiTroClb. */
  locationId?: string;
  locationName?: string;
  vaiTroTenant: VaiTroTaiKhoan[];
  vaiTroClb: VaiTroTaiKhoanClb[];
  lanDangNhapCuoi?: string;
  ngayTao?: string;
  /** V87: club of a shared desk account. */
  deskLocationId?: string;
}

export interface TaiKhoanListParams {
  page: number;
  pageSize: number;
  search?: string;
  dangHoatDong?: boolean;
}

/** Một cụm "vai trò nào tại CLB nào" ở chiều gửi lên. */
export interface GanVaiTroClb {
  locationId: string;
  vaiTroIds: string[];
}

/* Không có `tenantId`: đơn vị lấy từ phiên đăng nhập ở backend. */
export interface TaoTaiKhoanInput {
  dangNhap: string;
  matKhau: string;
  nhanVienId?: string;
  vaiTroTenantIds: string[];
  vaiTroClb: GanVaiTroClb[];
  /** V87: set = the shared desk account of this club (gets the reception role there, no employee). */
  deskLocationId?: string;
}

/** Đặt lại TOÀN BỘ vai trò: danh sách gửi lên là trạng thái sau lệnh. */
export interface DoiVaiTroTaiKhoanInput {
  vaiTroTenantIds: string[];
  vaiTroClb: GanVaiTroClb[];
}

/** V55 — một mã quyền trong danh mục. */
export interface MaQuyen {
  ma: string;
  moTa: string | null;
  nhom: string;
}

/** V55 — quyền riêng (cộng thêm ngoài vai trò) của một tài khoản. */
export interface QuyenRiengTaiKhoan {
  daCap: string[];
  /** Mã tài khoản đã có qua vai trò — màn đánh dấu "đã có", khỏi cấp trùng. */
  quaVaiTro: string[];
  khaDung: MaQuyen[];
  nhom: string[];
}
