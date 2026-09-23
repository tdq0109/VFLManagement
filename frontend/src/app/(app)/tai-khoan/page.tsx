import { PageHeader } from '@/components/ui';
import { tTrenServer } from '@/lib/i18n/ngonNguServer';
import { TaiKhoanScreen } from '@/features/tai-khoan';

/* Server component mỏng: chỉ dựng khung, màn thật nằm trong features/.

   Không chặn quyền ở đây. Màn client tự từ chối khi thiếu ACCOUNT_VIEW, và
   backend từ chối mọi lời gọi — một `redirect()` ở tầng này chỉ giấu màn đi, và
   giấu luôn lý do vì sao. */
export default async function Page() {
  const t = await tTrenServer();

  return (
    <div className="space-y-4 p-6">
      <PageHeader title={t('nav.taiKhoan')} description={t('trang.taiKhoanMoTa')} />
      <TaiKhoanScreen />
    </div>
  );
}
