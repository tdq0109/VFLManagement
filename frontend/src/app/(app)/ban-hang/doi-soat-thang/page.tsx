import { PageHeader } from '@/components/ui';
import { tTrenServer } from '@/lib/i18n/ngonNguServer';
import { DoiSoatThangScreen } from '@/features/phieu-thu';

/* Server component mỏng — mọi tương tác nằm trong <DoiSoatThangScreen> (client). */
export default async function Page() {
  const t = await tTrenServer();

  return (
    <div className="space-y-4 p-6">
      <PageHeader title={t('nav.doiSoatThang')} description={t('trang.doiSoatThangMoTa')} />
      <DoiSoatThangScreen />
    </div>
  );
}
