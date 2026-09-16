import { NextResponse } from 'next/server';
import { backend } from '@/lib/server/backend';
import { relay } from '@/lib/server/http';
import { setSession } from '@/lib/auth/session';
import type { DotnetAuthResponse } from '@/lib/auth/types';

/* Spring Boot x�c th?c -> Next d?t cookie httpOnly -> ch? tr? h? so user v? tr�nh duy?t.
   Token kh�ng bao gi? r?i kh?i t?ng server. */
export async function POST(req: Request): Promise<NextResponse> {
  const res = await backend('/auth/login', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: await req.text(),
  });

  if (!res.ok) return relay(res);

  const data = (await res.json()) as DotnetAuthResponse;
  await setSession({
    accessToken: data.accessToken,
    refreshToken: data.refreshToken,
    accessTtl: data.expiresIn,
    refreshTtl: data.refreshExpiresIn,
  });

  // Map backend UserInfo -> FE UserProfile format
  const user = {
    id: data.user.id,
    login: data.user.login,
    fullName: data.user.login,
    email: data.user.login,
    role: data.user.roles?.[0] ?? 'staff',
    locations: [],
    allLocations: data.user.roles?.includes('ADMIN') ?? false,
    activeTenantId: data.user.activeTenantId,
    activeTenantCode: data.user.activeTenantCode,
    tenants: data.user.tenants,
    roles: data.user.roles,
    permissions: data.user.permissions,
  };

  return NextResponse.json(user);
}