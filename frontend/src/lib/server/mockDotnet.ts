import 'server-only';
import { backend } from './backend';
import type { UserProfile } from '@/lib/auth/types';

/* Đích thứ hai của proxy /api/*: bộ giả lập tools/mock-dotnet.mjs, phục vụ các
   màn backend Spring chưa có endpoint (xem lib/manHinh.ts). Song song với
   dotnet.ts — cùng một tầng vận chuyển thô, khác mỗi địa chỉ.

   Chỉ dùng khi chạy dev VÀ đã bật cờ VFL_MOCK_API=1 — xem mockBatBuocTat()
   bên dưới. `npm run dev` tự bật tiến trình mock ở cổng 5099; đặt MOCK_API_URL
   nếu chạy mock ở chỗ khác. Không có đường nào bật mock ở production.

   Phiên đăng nhập là phiên THẬT, nên token gửi lên mock vô nghĩa với nó. Thay
   vì bịa một người dùng mock rồi chịu cảnh "CLB này không phải của bạn", proxy
   gửi kèm hồ sơ thật qua header x-mock-user: mock lấy đúng vai trò và đúng danh
   sách CLB của người đang đăng nhập, rồi tự chuyển dữ liệu mẫu về các CLB đó.
   Nhờ vậy bộ lọc CLB trên thanh trên và các luật phân quyền vẫn diễn đúng. */

const MAC_DINH = 'http://localhost:5099';

function baseUrl(): string {
  return (process.env.MOCK_API_URL ?? MAC_DINH).replace(/\/+$/, '');
}

/** Hồ sơ người dùng thật, nhớ theo access token.

    Mỗi lời gọi sang mock cần biết người đang đăng nhập là ai, mà hồ sơ chỉ lấy
    được bằng một lượt /auth/me sang backend thật. Không nhớ lại thì một màn mở
    ra là chục lượt /auth/me thừa. TTL ngắn hơn hạn access token (15 phút) để
    đổi vai trò không phải chờ lâu. */
const HAN_NHO = 60_000;
const NHO = new Map<string, { hoSo: UserProfile | null; luc: number }>();

async function hoSoNguoiDung(token: string | undefined): Promise<UserProfile | null> {
  if (!token) return null;

  const cu = NHO.get(token);
  if (cu && Date.now() - cu.luc < HAN_NHO) return cu.hoSo;

  let hoSo: UserProfile | null = null;
  try {
    const res = await backend('/v1/auth/me', { headers: { Authorization: `Bearer ${token}` } });
    if (res.ok) hoSo = (await res.json()) as UserProfile;
  } catch {
    /* Backend thật đang tắt — vẫn để mock chạy, chỉ là không có hồ sơ. */
  }

  /* Dọn bớt để Map không phình theo số token đã xoay vòng. */
  if (NHO.size > 32) NHO.clear();
  NHO.set(token, { hoSo, luc: Date.now() });
  return hoSo;
}

/** Header nhận diện gửi kèm sang mock. Rỗng khi chưa đọc được hồ sơ — mock sẽ
    lùi về người dùng mẫu của chính nó. */
export async function headerNhanDien(token: string | undefined): Promise<Record<string, string>> {
  const hoSo = await hoSoNguoiDung(token);
  if (!hoSo) return {};
  return { 'x-mock-user': Buffer.from(JSON.stringify(hoSo), 'utf8').toString('base64') };
}

/** Bộ giả lập có bị TẮT bắt buộc không.

    Trả true — nghĩa là cấm dùng mock — trong mọi trường hợp trừ đúng một:
    NODE_ENV không phải production VÀ VFL_MOCK_API được đặt thành '1' / 'true'.

    Nhánh tdq0109 mô tả mock là "chỉ dev" trong chú thích nhưng mã không có cổng
    nào kiểm tra NODE_ENV, nên một bản build production vẫn rơi vào mock khi
    backend chưa có endpoint. Cổng này là chỗ kiểm tra đó. */
export function mockBatBuocTat(): boolean {
  if (process.env.NODE_ENV === 'production') return true;
  const co = process.env.VFL_MOCK_API;
  return co !== '1' && co !== 'true';
}

/** Gọi thô sang bộ giả lập. `path` bắt đầu bằng `/`. */
export function mockDotnet(path: string, init?: RequestInit): Promise<Response> {
  const target = `${baseUrl()}${path.startsWith('/') ? path : `/${path}`}`;
  return fetch(target, { ...init, cache: 'no-store' });
}

/** Mock không chạy thì nói thẳng, đừng để màn hiện "lỗi không rõ". */
export function loiMockKhongChay(): { status: number; body: Record<string, unknown> } {
  return {
    status: 503,
    body: {
      type: 'about:blank',
      title: 'Bộ dữ liệu mẫu chưa chạy',
      status: 503,
      detail: `Màn này chưa có API ở backend nên lấy dữ liệu mẫu từ ${baseUrl()}, mà ở đó không có ai nghe. Chạy lại bằng npm run dev (tự bật mock), hoặc npm run mock ở một cửa sổ khác.`,
    },
  };
}
