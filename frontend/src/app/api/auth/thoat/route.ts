import type { NextResponse } from 'next/server';
import { chuyenHuong } from '@/lib/server/chuyenHuong';
import { clearSession } from '@/lib/auth/session';

/* Xoá phiên rồi về trang đăng nhập. Dạng điều hướng, khác /auth/logout dạng
   POST của nút Đăng xuất; dùng khi tầng server phát hiện phiên hỏng mà không tự
   xoá cookie được. */
export async function GET(): Promise<NextResponse> {
  await clearSession();
  return chuyenHuong('/dang-nhap');
}
