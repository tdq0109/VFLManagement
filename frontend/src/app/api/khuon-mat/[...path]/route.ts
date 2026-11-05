import { type NextRequest, NextResponse } from 'next/server';
import { backend } from '@/lib/server/backend';
import { getAccessToken } from '@/lib/auth/session';
import type { BackendUserInfo } from '@/lib/auth/types';

/* Proxy tới dịch vụ nhận diện khuôn mặt của POC (poc/face-checkin): /api/khuon-mat/<x> → {FACE_URL}/api/<x>.

   Dịch vụ KHÔNG có đăng nhập và giữ dữ liệu sinh trắc học, nên không bao giờ mở ra ngoài: nó chạy
   trong mạng nội bộ, chỉ frontend gọi tới, và chỉ cho qua khi
     1. có phiên ERP còn hiệu lực — kiểm thật với backend (/auth/me), không chỉ xem có cookie;
     2. người dùng có quyền check-in (cùng mã quyền với màn Check-in);
     3. đúng một trong các đường dẫn màn check-in dùng — không lộ trang kiosk hay API khác của POC.
   Đi cùng domain với web nên không cần CORS, và camera chạy được vì trang đã là https. */

const QUYEN = ['CHECKIN_PERFORM', 'ACCESS_CHECKIN'];

const DUONG_CHO_PHEP: Array<[string, RegExp]> = [
  ['POST', /^phien$/],
  ['POST', /^phien\/[\w-]+\/khung$/],
  ['GET', /^hoi-vien$/],
  ['DELETE', /^hoi-vien\/[\w.-]+$/],
  ['POST', /^dang-ky$/],
];

/* Mỗi khung hình (~8 lần/giây) đều qua đây: nhớ token đã kiểm trong 60 giây thay vì hỏi backend mỗi
   lần. Chỉ nhớ kết quả ĐẠT; token hết hạn sớm hơn thì backend vẫn chặn khi ghi lượt vào cửa. */
const NHO_MS = 60_000;
const TOI_DA_NHO = 500;
const daKiem = new Map<string, number>();

function loi(status: number, detail: string): NextResponse {
  return NextResponse.json(
    { type: 'about:blank', title: detail, status, detail },
    { status, headers: { 'content-type': 'application/problem+json' } },
  );
}

function coQuyen(u: BackendUserInfo): boolean {
  const cacQuyen = [...(u.permissions ?? []), ...Object.values(u.branchPermissions ?? {}).flat()];
  return cacQuyen.some((q) => QUYEN.includes(q));
}

/** null = cho qua; còn lại là phản hồi lỗi trả luôn cho trình duyệt. */
async function kiemNguoiDung(token: string | undefined): Promise<NextResponse | null> {
  if (!token) return loi(401, 'Phiên đăng nhập đã hết — tải lại trang.');
  const han = daKiem.get(token);
  if (han && han > Date.now()) return null;
  let res: Response;
  try {
    res = await backend('/auth/me', { headers: { Authorization: `Bearer ${token}` } });
  } catch {
    return loi(502, 'Không gọi được backend để kiểm phiên đăng nhập.');
  }
  if (res.status === 401) return loi(401, 'Phiên đăng nhập đã hết — tải lại trang.');
  if (!res.ok) return loi(502, `Backend trả ${res.status} khi kiểm phiên đăng nhập.`);
  if (!coQuyen((await res.json()) as BackendUserInfo)) {
    return loi(403, 'Tài khoản không có quyền check-in.');
  }
  if (daKiem.size >= TOI_DA_NHO) daKiem.clear();
  daKiem.set(token, Date.now() + NHO_MS);
  return null;
}

async function forward(req: NextRequest, ctx: { params: Promise<{ path: string[] }> }): Promise<NextResponse> {
  const goc = process.env.FACE_URL?.replace(/\/+$/, '');
  if (!goc) return loi(404, 'Chưa bật nhận diện khuôn mặt (thiếu FACE_URL).');

  const [token, { path }] = await Promise.all([getAccessToken(), ctx.params]);
  const duong = path.join('/');
  if (!DUONG_CHO_PHEP.some(([m, re]) => m === req.method && re.test(duong))) {
    return loi(404, 'Không có đường dẫn này.');
  }
  const chan = await kiemNguoiDung(token);
  if (chan) return chan;

  const coThan = req.method !== 'GET' && req.method !== 'DELETE';
  let upstream: Response;
  try {
    upstream = await fetch(`${goc}/api/${duong}`, {
      method: req.method,
      headers: coThan ? { 'content-type': 'application/json' } : undefined,
      body: coThan ? await req.arrayBuffer() : undefined,
      cache: 'no-store',
    });
  } catch {
    return loi(502, 'Không nối được dịch vụ nhận diện khuôn mặt.');
  }
  return new NextResponse(upstream.body, {
    status: upstream.status,
    headers: { 'content-type': upstream.headers.get('content-type') ?? 'application/json' },
  });
}

export const GET = forward;
export const POST = forward;
export const DELETE = forward;
