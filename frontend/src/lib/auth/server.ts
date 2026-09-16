import 'server-only';
import { backend } from '@/lib/server/backend';
import { getAccessToken } from './session';
import type { UserProfile, BackendUserInfo } from './types';

/* Doc ho so nguoi dung o server component (layout cua khu (app)). */
export async function getSessionUser(): Promise<UserProfile | null> {
  const token = await getAccessToken();
  if (!token) return null;
  try {
    const res = await backend('/auth/me', {
      headers: { Authorization: 'Bearer ' + token },
    });
    if (!res.ok) return null;
    const raw = (await res.json()) as BackendUserInfo;
    return {
      id: raw.id,
      login: raw.login,
      fullName: raw.login,
      email: raw.login,
      role: raw.roles?.[0] ?? 'staff',
      locations: [],
      allLocations: raw.roles?.includes('ADMIN') ?? false,
      activeTenantId: raw.activeTenantId,
      activeTenantCode: raw.activeTenantCode,
      tenants: raw.tenants,
      roles: raw.roles,
      permissions: raw.permissions,
    };
  } catch {
    return null;
  }
}