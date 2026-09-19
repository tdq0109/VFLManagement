import type { BackendUserInfo, UserProfile } from './types';

export function mapBackendUserInfo(raw: BackendUserInfo): UserProfile {
  return {
    id: raw.id,
    login: raw.login,
    fullName: raw.login,
    email: raw.login,
    role: raw.roles?.[0] ?? 'staff',
    locations: raw.locations ?? [],
    allLocations:
      raw.roles?.includes('DIRECTOR') || raw.roles?.includes('ADMIN') || false,
    activeTenantId: raw.activeTenantId,
    activeTenantCode: raw.activeTenantCode,
    tenants: raw.tenants,
    roles: raw.roles,
    permissions: raw.permissions,
    branchPermissions: raw.branchPermissions,
  };
}
