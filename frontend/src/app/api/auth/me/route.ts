import { NextResponse } from 'next/server';
import { backend } from '@/lib/server/backend';
import { khongGoiDuocBackend, relay } from '@/lib/server/http';
import { getAccessToken } from '@/lib/auth/session';
import { mapBackendUserInfo } from '@/lib/auth/mapUser';
import type { BackendUserInfo } from '@/lib/auth/types';

export async function GET(): Promise<NextResponse> {
  const token = await getAccessToken();
  if (!token) return NextResponse.json(null, { status: 401 });

  let res: Response;
  try {
    res = await backend('/auth/me', {
      headers: { Authorization: 'Bearer ' + token },
    });
  } catch {
    return khongGoiDuocBackend();
  }
  if (!res.ok) return relay(res);

  const raw = (await res.json()) as BackendUserInfo;

  return NextResponse.json(mapBackendUserInfo(raw));
}
