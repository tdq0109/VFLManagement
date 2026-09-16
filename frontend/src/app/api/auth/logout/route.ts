import { NextResponse } from 'next/server';
import { backend } from '@/lib/server/backend';
import { clearSession, getRefreshToken } from '@/lib/auth/session';

/* Bao backend thu hoi refresh token roi xoa cookie. */
export async function POST(): Promise<NextResponse> {
  const refreshToken = await getRefreshToken();
  if (refreshToken) {
    await backend('/auth/logout', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ refreshToken }),
    }).catch(() => undefined);
  }
  await clearSession();
  return NextResponse.json({ ok: true });
}