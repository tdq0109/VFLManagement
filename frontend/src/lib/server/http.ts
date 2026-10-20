import 'server-only';
import { NextResponse } from 'next/server';
import { tTrenServer } from '@/lib/i18n/ngonNguServer';

/* Chuyển nguyên một phản hồi từ .NET về cho client — giữ mã trạng thái, thân, và
   vài header an toàn. Dùng khi route handler không cần đọc/biến đổi thân (ví dụ
   trả lỗi ProblemDetails của .NET nguyên văn để form gắn lỗi field). */

const SAFE_HEADERS = ['content-type', 'content-disposition', 'cache-control'];

export function relay(res: Response): NextResponse {
  const headers = new Headers();
  for (const name of SAFE_HEADERS) {
    const value = res.headers.get(name);
    if (value) headers.set(name, value);
  }
  return new NextResponse(res.body, { status: res.status, headers });
}

/* Backend tắt hoặc khởi động lỗi (vd. DB thiếu migration nên Hibernate validate dừng app):
   fetch ném lỗi mạng. Trả 502 ProblemDetails có lý do — trước đây route handler để lỗi bay
   ra ngoài và Next trả 500 không nói gì, nên trông như lỗi code. */
export async function khongGoiDuocBackend(): Promise<NextResponse> {
  const t = await tTrenServer();
  return NextResponse.json(
    {
      type: 'about:blank',
      title: t('loi.backendKhongChay'),
      status: 502,
      code: 'BACKEND_UNREACHABLE',
      detail: t('loi.backendKhongChayChiTiet'),
    },
    { status: 502, headers: { 'content-type': 'application/problem+json' } },
  );
}
