import { PageHeader } from '@/components/ui';
import { tTrenServer } from '@/lib/i18n/ngonNguServer';
import { BaoCaoNgayScreen } from '@/features/bao-cao-ngay';

/* Server component mỏng — mọi tương tác nằm trong <BaoCaoNgayScreen> (client). */
export default async function Page() {
  const t = await tTrenServer();

  return (
    <div className="space-y-4 p-6">
      <PageHeader title={t('nav.baoCaoNgay')} description={t('trang.baoCaoNgayMoTa')} />
      <BaoCaoNgayScreen />
    </div>
  );
}
