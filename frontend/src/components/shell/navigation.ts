import type { Role } from '@/lib/auth/permissions';
import { hasMinRole } from '@/lib/auth/permissions';
import type { UserProfile } from '@/lib/auth/types';
import { manMacDinh } from '@/lib/manHinh';

/* Menu là dữ liệu, không phải JSX: thêm màn là thêm một dòng, quyền tự lọc.
   minRole là mức tối thiểu để thấy mục menu. */

export interface NavItem {
  /** Khoá i18n. */
  labelKey: string;
  href: string;
  minRole?: Role;
  /** Hiện mục khi có ít nhất một quyền thực ở tenant hoặc một CLB. */
  permissionAny?: readonly string[];
}

export const NAV: readonly NavItem[] = [
  { labelKey: 'nav.tongQuan', href: '/tong-quan' },
  { labelKey: 'nav.lead', href: '/lead' },
  { labelKey: 'nav.hoiVien', href: '/hoi-vien' },
  {
    labelKey: 'nav.khachHang',
    href: '/khach-hang',
    // MEMBER_MANAGE vẫn thấy lối vào để nhận trạng thái thiếu CUSTOMER_* rõ ràng;
    // màn đích không fetch dữ liệu nếu chưa có quyền khách hàng.
    permissionAny: ['CUSTOMER_READ', 'CUSTOMER_WRITE', 'MEMBER_MANAGE'],
  },
  {
    labelKey: 'nav.goiSanPham',
    href: '/goi-san-pham',
    permissionAny: ['PRODUCT_VIEW', 'CATALOG_VIEW', 'CATALOG_MANAGE', 'MEMBER_MANAGE'],
  },
  { labelKey: 'nav.nhanVien', href: '/nhan-vien', minRole: 'leader' },
  { labelKey: 'nav.sanPham', href: '/san-pham', minRole: 'leader' },
  { labelKey: 'nav.datLich', href: '/dat-lich' },
  { labelKey: 'nav.banHangQuay', href: '/ban-hang/quay' },
  /* Giám sát ca nhìn ca của người khác nên đặt từ cấp leader — thu ngân chỉ
     thấy ca của chính mình ở màn Bán vé ngày. Đây chỉ là ẩn mục menu, backend
     .NET mới là nơi chặn thật (mock trả 403 cho staff). */
  { labelKey: 'nav.giamSatCa', href: '/ban-hang/giam-sat-ca', minRole: 'leader' },
  { labelKey: 'nav.hopDong', href: '/ban-hang/hop-dong', minRole: 'staff' },
];

/** href của mọi màn trong menu. */
export const NAV_HREFS: readonly string[] = NAV.map((item) => item.href);

/** Màn mở khi vào `/` — màn đã nối API thật, xem lib/manHinh.ts. */
export const TRANG_MAC_DINH = manMacDinh(NAV_HREFS);

/* Lọc theo quyền THẬT, không chỉ theo vai trò: nhánh tdq0109 bỏ phần lọc quyền
   để mọi màn đều hiện khi còn chạy dữ liệu mẫu. Sau tích hợp, các màn hội viên
   và khách hàng gọi API thật nên phải giữ điều kiện quyền — ẩn mục menu không
   phải cơ chế bảo vệ, nhưng hiện một mục mà mọi lời gọi đều 403 cũng không phải
   trải nghiệm đúng. Backend vẫn là nơi quyết định mọi mutation. */
export function visibleNav(
  user: Pick<UserProfile, 'role' | 'permissions' | 'branchPermissions'>,
): NavItem[] {
  const permissions = new Set([
    ...(user.permissions ?? []),
    ...Object.values(user.branchPermissions ?? {}).flat(),
  ]);
  return NAV.filter(
    (item) =>
      (item.minRole === undefined || hasMinRole(user, item.minRole)) &&
      (item.permissionAny === undefined || item.permissionAny.some((code) => permissions.has(code))),
  );
}
