import type { Location } from '@/lib/api/types';

/* H? so ngu?i dùng — d?ng b? v?i Spring Boot TokenResponse.UserInfo.
   Backend tr? c? tenants/roles/permissions. FE map sang format cu. */

export type { Location };

export interface UserProfile {
  id: number;
  login: string;
  fullName?: string;
  email?: string;
  /** Mã vai trò: ctv | staff | coach | leader | accountant | manager | director | ceo */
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
  locations?: { id: string; name: string; shortName?: string }[];
}
