import { type NextRequest, NextResponse } from 'next/server';
import { backend } from '@/lib/server/backend';
import { headerNhanDien, loiMockKhongChay, mockBatBuocTat, mockDotnet } from '@/lib/server/mockDotnet';
import { getAccessToken } from '@/lib/auth/session';
import { apiCoThat } from '@/lib/manHinh';

/* Proxy chung: mọi /api/<x> không phải /api/auth/* đi tới backend Spring, gắn
   Authorization: Bearer lấy từ cookie httpOnly.

   ĐÍCH MẶC ĐỊNH LÀ BACKEND THẬT. Bản trên nhánh tdq0109 chọn đích theo đường
   dẫn: nhóm chưa khai báo "đã có API" tự động rơi sang bộ giả lập. Cách đó
   khiến một backend đang lỗi, đang tắt hay trả 403 hiện ra thành dữ liệu mẫu
   trông như thành công — và các nhóm hội viên/khách hàng thực ra đã có API
   thật. Sau tích hợp, bộ giả lập chỉ chạy khi có cờ VFL_MOCK_API=1 và
   NODE_ENV !== 'production'; mọi trường hợp khác, lỗi API là lỗi API.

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
  /* Next 16: `params` là Promise, phải await trước khi dựng đường dẫn. */
  const [token, { path }] = await Promise.all([getAccessToken(), ctx.params]);
  const duongDan = `/${path.join('/')}`;
  const target = `${duongDan}${req.nextUrl.search}`;

  /* Hai điều kiện, cả hai đều phải đúng thì mới được dùng dữ liệu mẫu:
       1. bộ giả lập được bật rõ ràng và không phải production (mockBatBuocTat);
       2. nhóm endpoint này thực sự chưa có backend (apiCoThat).
     Thiếu bất kỳ điều nào → đi backend thật. */
  const dungMock = !mockBatBuocTat() && !apiCoThat(duongDan);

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
    upstream = dungMock ? await mockDotnet(target, init) : await backend(target, init);
  } catch (err) {
    /* Backend thật không chạy được là lỗi thật: trả 502 kèm lý do, KHÔNG lùi
       sang dữ liệu mẫu. Chỉ khi đang cố tình chạy mock mà mock tắt thì mới nói
       về mock. */
    if (!dungMock) {
      return NextResponse.json(
        {
          type: 'about:blank',
          title: 'Không gọi được backend',
          status: 502,
          detail: `Proxy không gọi được ${duongDan} ở backend. Kiểm tra DOTNET_API_URL và tiến trình backend.`,
        },
        { status: 502, headers: { 'content-type': 'application/problem+json' } },
      );
    }
    void err;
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
