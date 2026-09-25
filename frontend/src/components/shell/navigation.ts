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
  /** Ẩn với vai trò từ mức này trở lên (mục chỉ dành cho cấp dưới). */
  anTuRole?: Role;
  /** Chỉ quản trị nền tảng (UserProfile.platformAdmin) mới thấy. */
  chiNenTang?: boolean;
}

export const NAV: readonly NavItem[] = [
  { labelKey: 'nav.tongQuan', href: '/tong-quan' },
  /* Sale/PT làm việc ở màn riêng; Khách tiềm năng là màn thống kê của Quản lý
     trở lên (có phần Hiệu suất bán hàng). /lead đứng trước để vẫn là trang mặc
     định; Sale/PT vào /lead sẽ được LeadScreen đưa sang /lead/cua-toi. */
  { labelKey: 'nav.lead', href: '/lead', minRole: 'manager' },
  { labelKey: 'nav.hieuSuatCuaToi', href: '/lead/cua-toi', anTuRole: 'manager' },
  { labelKey: 'nav.manLamViec', href: '/lead/cua-toi/lam-viec', anTuRole: 'manager' },
  { labelKey: 'nav.hoiVien', href: '/hoi-vien' },
  { labelKey: 'nav.nhanVien', href: '/nhan-vien', minRole: 'leader' },
  { labelKey: 'nav.sanPham', href: '/san-pham', minRole: 'leader' },
  { labelKey: 'nav.datLich', href: '/dat-lich' },
  { labelKey: 'nav.banHangQuay', href: '/ban-hang/quay' },
  /* Giám sát ca nhìn ca của người khác nên đặt từ cấp leader — thu ngân chỉ
     thấy ca của chính mình ở màn Bán vé ngày. Đây chỉ là ẩn mục menu, backend
     .NET mới là nơi chặn thật (mock trả 403 cho staff). */
  { labelKey: 'nav.giamSatCa', href: '/ban-hang/giam-sat-ca', minRole: 'leader' },
  { labelKey: 'nav.hopDong', href: '/ban-hang/hop-dong', minRole: 'staff' },
  /* Tạo / quản lý doanh nghiệp (tenant) dùng thử — chỉ quản trị nền tảng. */
  { labelKey: 'nav.quanTriTenant', href: '/quan-tri/doanh-nghiep', chiNenTang: true },
];

/** href của mọi màn trong menu. */
export const NAV_HREFS: readonly string[] = NAV.map((item) => item.href);

/** Màn mở khi vào `/` — màn đã nối API thật, xem lib/manHinh.ts. */
export const TRANG_MAC_DINH = manMacDinh(NAV_HREFS);

/* Mọi màn đều hiện, kể cả màn chưa nối API ở backend: màn đó chạy bằng dữ liệu
   mẫu và có dải nhắc riêng (DaiDuLieuMau). Lọc ở đây chỉ còn theo vai trò. */
export function visibleNav(user: Pick<UserProfile, 'role' | 'platformAdmin'>): NavItem[] {
  return NAV.filter(
    (item) =>
      (!item.chiNenTang || Boolean(user.platformAdmin)) &&
      (item.minRole === undefined || hasMinRole(user, item.minRole)) &&
      (item.anTuRole === undefined || !hasMinRole(user, item.anTuRole)),
  );
}
