import { NextResponse } from 'next/server';
import { backend } from '@/lib/server/backend';
import { relay } from '@/lib/server/http';
import { getAccessToken } from '@/lib/auth/session';
import type { BackendUserInfo } from '@/lib/auth/types';

export async function GET(): Promise<NextResponse> {
  const token = await getAccessToken();
  if (!token) return NextResponse.json(null, { status: 401 });

  const res = await backend('/auth/me', {
    headers: { Authorization: 'Bearer ' + token },
  });
  if (!res.ok) return relay(res);

  const raw = (await res.json()) as BackendUserInfo;

  const user = {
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

  return NextResponse.json(user);
}