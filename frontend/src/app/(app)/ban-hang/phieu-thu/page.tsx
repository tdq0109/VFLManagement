import { PageHeader } from '@/components/ui';
import { tTrenServer } from '@/lib/i18n/ngonNguServer';
import { PhieuThuScreen } from '@/features/phieu-thu';

/* Server component mỏng — mọi tương tác nằm trong <PhieuThuScreen> (client). */
export default async function Page() {
  const t = await tTrenServer();

  return (
    <div className="space-y-4 p-6">
      <PageHeader title={t('nav.phieuThu')} description={t('trang.phieuThuMoTa')} />
      <PhieuThuScreen />
    </div>
  );
}
