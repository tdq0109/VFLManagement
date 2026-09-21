'use client';

import { usePathname } from 'next/navigation';
import { duLieuMau } from '@/lib/manHinh';
import { useT } from './NgonNguProvider';

/* Dải nhắc ở đầu màn chưa nối API: số liệu đang xem là dữ liệu mẫu do bộ giả
   lập trả về, không phải số liệu thật.

   Bắt buộc phải có. Các màn này trông y hệt màn thật — có bảng, có tiền, có
   biểu đồ — nên không nói rõ thì sớm muộn cũng có người chụp màn hình gửi đi
   như báo cáo. Nối API cho màn nào thì thêm href vào MAN_CO_API trong
   lib/manHinh.ts, dải này tự biến mất. */
export function DaiDuLieuMau() {
  const pathname = usePathname();
  const t = useT();

  if (!duLieuMau(pathname)) return null;

  return (
    <div
      role="status"
      className="flex flex-wrap items-center gap-x-2 gap-y-1 border-b border-line bg-pill-warn-bg px-4 py-1.5 text-xs text-pill-warn-fg"
    >
      <span className="font-semibold">{t('duLieuMau.nhan')}</span>
      <span>{t('duLieuMau.moTa')}</span>
    </div>
  );
}
