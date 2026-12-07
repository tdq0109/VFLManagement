import { hasMinRole, ROLE_RANK, type Role } from './permissions';
import type { UserProfile } from './types';

/* Ma trận phân quyền: bảng tra "vai trò nào làm được việc gì", hiển thị ở màn
   Nhân viên để người vận hành đối chiếu. Mỗi mục ghi cấp bậc tối thiểu.

   Đây là bản sao để hiển thị, không phải nguồn sự thật — quyền thật do backend
   .NET quyết. nhomKhoa và nhanKhoa chứa khoá i18n, đọc bằng t(cap.nhanKhoa). */

export interface Capability {
  id: string;
  /** Khoá i18n của nhóm, dùng để gom dòng trong bảng. Gom theo khoá chứ không
      theo chữ đã dịch: đổi ngôn ngữ không được làm bảng gom lại khác đi. */
  nhomKhoa: string;
  /** Khoá i18n của tên quyền. */
  nhanKhoa: string;
  minRank: number;
}

export const CAPABILITIES: Capability[] = [
  { id: 'hoi-vien.xem', nhomKhoa: 'quyen.nhom.hoiVien', nhanKhoa: 'quyen.hoi-vien.xem', minRank: ROLE_RANK.ctv },
  { id: 'hoi-vien.them', nhomKhoa: 'quyen.nhom.hoiVien', nhanKhoa: 'quyen.hoi-vien.them', minRank: ROLE_RANK.staff },
  { id: 'hoi-vien.trang-thai', nhomKhoa: 'quyen.nhom.hoiVien', nhanKhoa: 'chung.doiTrangThai', minRank: ROLE_RANK.leader },

  { id: 'nhan-vien.xem', nhomKhoa: 'quyen.nhom.nhanVien', nhanKhoa: 'quyen.nhan-vien.xem', minRank: ROLE_RANK.leader },
  { id: 'nhan-vien.sua', nhomKhoa: 'quyen.nhom.nhanVien', nhanKhoa: 'quyen.nhan-vien.sua', minRank: ROLE_RANK.manager },
  { id: 'nhan-vien.vai-tro', nhomKhoa: 'quyen.nhom.nhanVien', nhanKhoa: 'quyen.nhan-vien.vai-tro', minRank: ROLE_RANK.manager },
  { id: 'nhan-vien.all-club', nhomKhoa: 'quyen.nhom.nhanVien', nhanKhoa: 'quyen.nhan-vien.all-club', minRank: ROLE_RANK.director },

  { id: 'san-pham.xem', nhomKhoa: 'quyen.nhom.sanPham', nhanKhoa: 'quyen.san-pham.xem', minRank: ROLE_RANK.staff },
  { id: 'san-pham.sua', nhomKhoa: 'quyen.nhom.sanPham', nhanKhoa: 'quyen.san-pham.sua', minRank: ROLE_RANK.manager },

  { id: 'ban-hang.quay', nhomKhoa: 'quyen.nhom.banHang', nhanKhoa: 'quyen.ban-hang.quay', minRank: ROLE_RANK.staff },
  { id: 'ban-hang.hop-dong', nhomKhoa: 'quyen.nhom.banHang', nhanKhoa: 'quyen.ban-hang.hop-dong', minRank: ROLE_RANK.staff },
  { id: 'ban-hang.xac-minh', nhomKhoa: 'quyen.nhom.banHang', nhanKhoa: 'quyen.ban-hang.xac-minh', minRank: ROLE_RANK.accountant },
  { id: 'ban-hang.huy', nhomKhoa: 'quyen.nhom.banHang', nhanKhoa: 'quyen.ban-hang.huy', minRank: ROLE_RANK.director },

  { id: 'bao-cao.clb', nhomKhoa: 'quyen.nhom.baoCao', nhanKhoa: 'quyen.bao-cao.clb', minRank: ROLE_RANK.leader },
  { id: 'bao-cao.toan-he-thong', nhomKhoa: 'quyen.nhom.baoCao', nhanKhoa: 'quyen.bao-cao.toan-he-thong', minRank: ROLE_RANK.director },
];

/** Nhóm quyền theo nhomKhoa, giữ nguyên thứ tự khai báo. */
export function capabilitiesByGroup(): { nhomKhoa: string; items: Capability[] }[] {
  const out: { nhomKhoa: string; items: Capability[] }[] = [];
  for (const cap of CAPABILITIES) {
    const last = out[out.length - 1];
    if (last && last.nhomKhoa === cap.nhomKhoa) last.items.push(cap);
    else out.push({ nhomKhoa: cap.nhomKhoa, items: [cap] });
  }
  return out;
}

export function roleHasCapability(role: Role, cap: Capability): boolean {
  return ROLE_RANK[role] >= cap.minRank;
}

/**
 * Người dùng có quyền `code` tại CLB `locationId` không.
 *
 * <p>Quyền đến từ backend: `permissions` là các grant cấp tenant, `branchPermissions` là grant
 * theo từng CLB. Có quyền ở CLB A KHÔNG cho thao tác ở CLB B — đó là lý do hàm này nhận
 * `locationId` thay vì chỉ tra một danh sách phẳng.
 *
 * <p>Đây chỉ để quyết định hiện hay ẩn nút. Backend kiểm lại ở mọi lệnh ghi, và ẩn nút không
 * phải cơ chế bảo vệ — nó chỉ để người không có quyền không phải bấm rồi mới biết.
 */
export function coQuyenTaiClb(
  user: Pick<UserProfile, 'permissions' | 'branchPermissions'>,
  code: string,
  locationId?: string | null,
): boolean {
  if (user.permissions?.includes(code)) return true;
  if (!locationId) return false;
  return user.branchPermissions?.[locationId]?.includes(code) ?? false;
}

/** Có quyền `code` ở tenant hoặc ở BẤT KỲ CLB nào (quyền vai trò hay quyền riêng của tài khoản). */
export function coQuyenBatKy(
  user: Pick<UserProfile, 'permissions' | 'branchPermissions'>,
  code: string,
): boolean {
  if (user.permissions?.includes(code)) return true;
  return Object.values(user.branchPermissions ?? {}).some((ds) => ds.includes(code));
}

/**
 * Direct manager without HR_VIEW: the backend grants HR_TEAM_VIEW at sign-in when the account manages someone's
 * primary position. The employee screen then shows only their direct reports (list, profile, leave to approve).
 */
export function onlyDirectReports(user: Pick<UserProfile, 'permissions' | 'branchPermissions'>): boolean {
  return !coQuyenBatKy(user, 'HR_VIEW') && coQuyenBatKy(user, 'HR_TEAM_VIEW');
}

/** V55 — sửa danh mục nguồn lead: bật / tắt bằng LEAD_SOURCE_MANAGE (Vai trò & quyền hoặc quyền riêng). */
export function duocSuaNguonLead(user: Pick<UserProfile, 'role' | 'permissions' | 'branchPermissions'>): boolean {
  return hasMinRole(user, 'ceo') || coQuyenBatKy(user, 'LEAD_SOURCE_MANAGE');
}

/** V55 — xem màn Lead (mọi lead của tất cả sale): Quản lý trở lên, hoặc có LEAD_VIEW_ALL. */
export function duocXemMoiLead(user: Pick<UserProfile, 'role' | 'permissions' | 'branchPermissions'>): boolean {
  return hasMinRole(user, 'manager') || coQuyenBatKy(user, 'LEAD_VIEW_ALL');
}
