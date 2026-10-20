import { NextResponse } from 'next/server';
import { backend } from '@/lib/server/backend';
import { khongGoiDuocBackend, relay } from '@/lib/server/http';
import { setSession } from '@/lib/auth/session';
import { mapBackendUserInfo } from '@/lib/auth/mapUser';
import type { DotnetAuthResponse } from '@/lib/auth/types';

/* Spring Boot x�c th?c -> Next d?t cookie httpOnly -> ch? tr? h? so user v? tr�nh duy?t.
   Token kh�ng bao gi? r?i kh?i t?ng server. */
export async function POST(req: Request): Promise<NextResponse> {
  let res: Response;
  try {
    res = await backend('/auth/login', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: await req.text(),
    });
  } catch {
    return khongGoiDuocBackend();
  }

  if (!res.ok) return relay(res);

  const data = (await res.json()) as DotnetAuthResponse;
  await setSession({
    accessToken: data.accessToken,
    refreshToken: data.refreshToken,
    accessTtl: data.expiresIn,
    refreshTtl: data.refreshExpiresIn,
  });

  return NextResponse.json(mapBackendUserInfo(data.user));
}
