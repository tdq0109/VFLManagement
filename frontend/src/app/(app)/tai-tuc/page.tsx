import { redirect } from 'next/navigation';
import { PageHeader } from '@/components/ui';
import { getSessionUser } from '@/lib/auth/server';
import { tTrenServer } from '@/lib/i18n/ngonNguServer';
import { TaiTucScreen } from '@/features/tai-tuc';
import { HREF_SAP_HET_HAN_CUA_TOI } from '@/features/tai-tuc/duongDan';

/* Server component mỏng: chỉ dựng khung, màn thật nằm trong features/.

   Màn này bị tắt cho vai trò của người dùng (V54 — vd Sale) thì mọi lối vào /tai-tuc (Tổng quan "Xem tất cả",
   thông báo gói sắp hết hạn, link cũ) đưa họ sang tab Gói sắp hết hạn trong Màn làm việc. */
export default async function Page() {
  const user = await getSessionUser();
  if (user?.anManHinh?.includes('/tai-tuc') && user.role !== 'reception') redirect(HREF_SAP_HET_HAN_CUA_TOI);
  const t = await tTrenServer();

  return (
    <div className="space-y-4 p-6">
      <PageHeader title={t('trang.taiTucTieuDe')} description={t('trang.taiTucMoTa')} />
      <TaiTucScreen />
    </div>
  );
}
