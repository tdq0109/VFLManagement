import { redirect } from 'next/navigation';
import { trangMacDinhCua } from '@/components/shell/navigation';
import { getSessionUser } from '@/lib/auth/server';

/* Trang gốc: đưa người dùng tới màn đầu tiên HỌ có quyền dùng.

   Bản trước chuyển mọi người tới cùng một màn (`/lead`), nên tài khoản không có quyền Lead
   vừa đăng nhập đã rơi vào màn toàn lỗi 403. Không đọc được phiên thì để khu đã đăng nhập tự
   xử lý như mọi đường dẫn khác. */
export default async function Page() {
  const user = await getSessionUser();
  if (!user) redirect('/api/auth/thoat');
  redirect(trangMacDinhCua(user));
}
