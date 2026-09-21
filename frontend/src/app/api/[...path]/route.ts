import { type NextRequest, NextResponse } from 'next/server';
import { dotnet } from '@/lib/server/dotnet';
import { headerNhanDien, loiMockKhongChay, mockDotnet } from '@/lib/server/mockDotnet';
import { getAccessToken } from '@/lib/auth/session';
import { apiCoThat } from '@/lib/manHinh';

/* Proxy chung: mọi /api/<x> không phải /api/auth/* đi tới backend, gắn
   Authorization: Bearer lấy từ cookie httpOnly.

   Hai đích, chọn theo đường dẫn (lib/manHinh.ts là nơi khai báo):
     · nhóm đã có endpoint thật → {DOTNET_API_URL}/<x>
     · nhóm chưa có            → bộ giả lập, kèm hồ sơ người dùng thật

   Chỉ đọc cookie, chuyển tiếp, gắn header — cần logic nghiệp vụ ở đây nghĩa là
   endpoint backend còn thiếu. Không tự refresh khi 401, lib/api/client.ts lo
   việc đó. */

const HOP_BY_HOP = new Set([
  'connection',
  'keep-alive',
  'transfer-encoding',
  'upgrade',
  'host',
  'content-length',
]);

async function forward(
  req: NextRequest,
  ctx: { params: Promise<{ path: string[] }> },
): Promise<NextResponse> {
  /* Next 15: `params` là Promise, phải await trước khi dựng đường dẫn. */
  const [token, { path }] = await Promise.all([getAccessToken(), ctx.params]);
  const duongDan = `/${path.join('/')}`;
  const target = `${duongDan}${req.nextUrl.search}`;
  const dungMock = !apiCoThat(duongDan);

  const headers = new Headers();
  req.headers.forEach((value, key) => {
    if (!HOP_BY_HOP.has(key) && key !== 'authorization' && key !== 'cookie') {
      headers.set(key, value);
    }
  });
  if (token) headers.set('authorization', `Bearer ${token}`);
  if (dungMock) {
    for (const [k, v] of Object.entries(await headerNhanDien(token))) headers.set(k, v);
  }

  const hasBody = req.method !== 'GET' && req.method !== 'HEAD';
  const init: RequestInit = {
    method: req.method,
    headers,
    body: hasBody ? await req.arrayBuffer() : undefined,
  };

  let upstream: Response;
  try {
    upstream = dungMock ? await mockDotnet(target, init) : await dotnet(target, init);
  } catch (err) {
    if (!dungMock) throw err;
    const { status, body } = loiMockKhongChay();
    return NextResponse.json(body, { status });
  }

  const resHeaders = new Headers();
  upstream.headers.forEach((value, key) => {
    if (!HOP_BY_HOP.has(key) && key !== 'set-cookie') {
      resHeaders.set(key, value);
    }
  });
  return new NextResponse(upstream.body, { status: upstream.status, headers: resHeaders });
}

export const GET = forward;
export const POST = forward;
export const PUT = forward;
export const PATCH = forward;
export const DELETE = forward;
