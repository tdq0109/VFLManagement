import { PageHeader } from '@/components/ui';
import { tTrenServer } from '@/lib/i18n/ngonNguServer';
import { LopNhomScreen } from '@/features/lop-nhom';

/* Server component mỏng — mọi tương tác nằm trong <LopNhomScreen> (client). */
export default async function Page() {
  const t = await tTrenServer();

  return (
    <div className="space-y-4 p-6">
      <PageHeader title={t('nav.lopNhom')} description={t('trang.lopNhomMoTa')} />
      <LopNhomScreen />
    </div>
  );
}
