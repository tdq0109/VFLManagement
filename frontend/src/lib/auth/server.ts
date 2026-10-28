import 'server-only';
import { backend } from '@/lib/server/backend';
import { getAccessToken } from './session';
import { mapBackendUserInfo } from './mapUser';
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
    return mapBackendUserInfo(raw);
  } catch {
    return null;
  }
}
