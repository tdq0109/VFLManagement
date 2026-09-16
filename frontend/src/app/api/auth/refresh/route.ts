import { NextResponse } from 'next/server';
import { backend } from '@/lib/server/backend';
import { relay } from '@/lib/server/http';
import { clearSession, getRefreshToken, setSession } from '@/lib/auth/session';
import type { DotnetAuthResponse } from '@/lib/auth/types';
import { tTrenServer } from '@/lib/i18n/ngonNguServer';

/* Doi refresh token lay cap token moi. */
export async function POST(): Promise<NextResponse> {
  const refreshToken = await getRefreshToken();
  if (!refreshToken) {
    const t = await tTrenServer();
    return NextResponse.json({ title: t('loi.phienKetThuc') }, { status: 401 });
  }

  const res = await backend('/auth/refresh', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ refreshToken }),
  });

  if (!res.ok) {
    await clearSession();
    return relay(res);
  }

  const data = (await res.json()) as DotnetAuthResponse;
  await setSession({
    accessToken: data.accessToken,
    refreshToken: data.refreshToken,
    accessTtl: data.expiresIn,
    refreshTtl: data.refreshExpiresIn,
  });
  return NextResponse.json({ ok: true });
}