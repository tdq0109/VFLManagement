import { ROLE_RANK } from './permissions';
import type { BackendUserInfo, UserProfile } from './types';

/**
 * Mã vai trò của backend → từ vựng vai trò của frontend.
 *
 * Backend trả mã VIẾT HOA (`ADMIN`, `DIRECTOR`…), còn `ROLE_RANK` khai bằng chữ thường. Bản cũ
 * lấy thẳng `raw.roles?.[0]`, nên `rankOf('ADMIN')` rơi vào nhánh mặc định và trả 0 — thấp hơn
 * cả cộng tác viên. Hậu quả đo được (kiểm thử 23/09): quản trị viên không thấy nút
 * "Lập hợp đồng", vì mục đó gác bằng `hasMinRole(actor, 'staff')`.
 *
 * Lấy vai trò CAO NHẤT trong số các mã hiểu được, không phải phần tử đầu tiên: thứ tự backend
 * trả về không có ý nghĩa, và một người có cả `STAFF` lẫn `ADMIN` phải được tính theo `ADMIN`.
 *
 * Mã lạ bị bỏ qua thay vì hạ mọi thứ xuống 0. Không còn mã nào hiểu được thì lùi về `staff` —
 * và dù sao đi nữa, quyền THẬT vẫn do grant quyết định, không do dòng này.
 */
function vaiTroCaoNhat(roles: string[] | undefined): string {
  const biet = (roles ?? [])
    .map((r) => r.trim().toLowerCase())
    .filter((r) => r in ROLE_RANK);
  if (biet.length === 0) return 'staff';
  return biet.reduce((a, b) =>
    (ROLE_RANK as Record<string, number>)[b]! > (ROLE_RANK as Record<string, number>)[a]! ? b : a,
  );
}

export function mapBackendUserInfo(raw: BackendUserInfo): UserProfile {
  return {
    id: raw.id,
    login: raw.login,
    fullName: raw.fullName ?? raw.login,
    email: raw.email ?? raw.login,
    employeeId: raw.employeeId ?? undefined,
    role: vaiTroCaoNhat(raw.roles),
    locations: raw.locations ?? [],
    /* Lấy cờ backend tính (vai trò điều hành HOẶC có vai trò tại mọi CLB — Sale bán ở mọi CLB, 01/11).
       Backend cũ chưa trả thì lùi về suy theo vai trò như trước. */
    allLocations:
      raw.allLocations ?? (raw.roles?.includes('DIRECTOR') || raw.roles?.includes('ADMIN') || false),
    activeTenantId: raw.activeTenantId,
    activeTenantCode: raw.activeTenantCode,
    tenants: raw.tenants,
    roles: raw.roles,
    permissions: raw.permissions,
    branchPermissions: raw.branchPermissions,
    /* Doanh nghiệp đang đăng nhập (UserProfileService.enrich) — thiếu thì Topbar không hiện
       nhãn dùng thử và menu Quản trị doanh nghiệp không bao giờ hiện với quản trị nền tảng. */
    tenantName: raw.tenantName,
    tenantTrial: raw.tenantTrial,
    trialEndsAt: raw.trialEndsAt,
    platformAdmin: raw.platformAdmin,
    anManHinh: raw.anManHinh ?? [],
    manMoDau: raw.manMoDau ?? undefined,
    deskLocationId: raw.deskLocationId ?? undefined,
  };
}
