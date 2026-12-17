import type { Location } from '@/lib/api/types';

/* H? so ngu?i dùng — d?ng b? v?i Spring Boot TokenResponse.UserInfo.
   Backend tr? c? tenants/roles/permissions. FE map sang format cu. */

export type { Location };

export interface UserProfile {
  id: number;
  login: string;
  fullName?: string;
  email?: string;
  /** id NHÂN VIÊN gắn với tài khoản (khác `id` là id tài khoản). Lead gắn theo id nhân viên. */
  employeeId?: string;
  /** Mã vai trò (xem ROLE_RANK): ctv | staff | coach | sale | reception | cashier | marketing | leader |
      pt_manager | accountant | chief_accountant | manager | director | ceo | admin */
  role: string;
  /** Các CLB ngu?i này du?c phép thao tác. */
  locations: Location[];
  /** C? "toàn h? th?ng" d? ch? Giám d?c / CEO. */
  allLocations: boolean;
  /** Tenant hi?n t?i */
  activeTenantId?: number;
  activeTenantCode?: string;
  tenants?: TenantSummary[];
  roles?: string[];
  permissions?: string[];
  branchPermissions?: Record<string, string[]>;
  /** Tên doanh nghiệp (tenant) đang đăng nhập. */
  tenantName?: string;
  /** Doanh nghiệp dùng thử — hiện nhãn "Dùng thử" trên thanh trên. */
  tenantTrial?: boolean;
  /** Hạn dùng thử, ISO-8601. */
  trialEndsAt?: string | null;
  /** Quản trị nền tảng — thấy màn Quản trị doanh nghiệp. */
  platformAdmin?: boolean;
  /** V54 — href các màn Admin tắt cho vai trò của người này (màn Vai trò & quyền). */
  anManHinh?: string[];
  /** V54 — màn mở ra khi đăng nhập; không có = màn đầu tiên trên menu. */
  manMoDau?: string;
  /** V87: club id when this is the club's shared desk account. */
  deskLocationId?: string;
}

export interface TenantSummary {
  id: number;
  code: string;
  name: string;
}

/** Thân ph?n h?i c?a `POST {BACKEND}/auth/login` và `/auth/refresh`. */
export interface DotnetAuthResponse {
  accessToken: string;
  refreshToken: string;
  tokenType?: string;
  /** H?n access token, tính b?ng giây. */
  expiresIn: number;
  /** H?n refresh token, tính b?ng giây. Thi?u thì dùng m?c d?nh 30 ngày. */
  refreshExpiresIn?: number;
  user: BackendUserInfo;
}

/** Raw user info from Spring Boot backend */
export interface BackendUserInfo {
  id: number;
  login: string;
  activeTenantId?: number;
  activeTenantCode?: string;
  tenants?: TenantSummary[];
  roles?: string[];
  permissions?: string[];
  branchPermissions?: Record<string, string[]>;
  /** Danh sách CLB kèm tài khoản nhận để các màn thu tiền dựng VietQR. */
  /** Toàn hệ thống (UserProfileService.enrich): vai trò điều hành, hoặc có vai trò tại mọi CLB đang hoạt động. */
  allLocations?: boolean;
  /** V54 — màn tắt theo vai trò và màn mở đầu. */
  anManHinh?: string[];
  manMoDau?: string | null;
  deskLocationId?: string | null;
  locations?: Location[];
  fullName?: string;
  email?: string;
  employeeId?: string | null;
  tenantName?: string;
  tenantTrial?: boolean;
  trialEndsAt?: string | null;
  platformAdmin?: boolean;
}
