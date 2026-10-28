import { NextResponse } from 'next/server';

/* Điều hướng 307 bằng đường dẫn TƯƠNG ĐỐI.

   Không dựng URL tuyệt đối từ `req.nextUrl.origin`: khi chạy `next start` /
   standalone sau reverse proxy (Caddy trên VPS), origin đó là địa chỉ máy chủ
   Next đang nghe — ví dụ `https://0.0.0.0:3000` — chứ không phải tên miền người
   dùng gõ, nên trình duyệt bị đẩy sang một địa chỉ chết. Location tương đối
   (RFC 9110 §10.2.2) để trình duyệt tự ghép với tên miền hiện tại.

   `duongDan` phải là đường dẫn nội bộ (bắt đầu bằng một dấu `/`) — truyền vào
   kết quả của `internalPath()` hoặc một hằng. */
export function chuyenHuong(duongDan: string): NextResponse {
  return new NextResponse(null, { status: 307, headers: { Location: duongDan } });
}
