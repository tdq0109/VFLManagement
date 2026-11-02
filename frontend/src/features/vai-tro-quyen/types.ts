/* Vai trò & quyền (SYS-03). Khớp `QuyenVaiTroViews` ở backend. */

export interface VaiTro {
  id: string;
  ma: string;
  ten: string;
  /** Số tài khoản đang giữ vai trò (cấp công ty hoặc CLB). */
  soTaiKhoan: number;
  /** Mã quyền đang bật. */
  quyen: string[];
  /** Vai trò ADMIN: luôn giữ ROLE_PERMISSION_MANAGE. */
  quanTri: boolean;
  /** V53 — "Làm việc ở mọi CLB": người giữ vai trò này được tính có vai trò tại mọi CLB. */
  moiClb?: boolean;
  /** V54 — href các màn ẩn với vai trò này. */
  anManHinh?: string[];
  /** V54 — màn mở ra khi đăng nhập; null = màn đầu tiên trên menu. */
  manMoDau?: string | null;
}

export interface Quyen {
  ma: string;
  moTa?: string | null;
  nhom: string;
}

export interface BangQuyen {
  vaiTro: VaiTro[];
  quyen: Quyen[];
  /** Thứ tự nhóm để vẽ. */
  nhom: string[];
}
