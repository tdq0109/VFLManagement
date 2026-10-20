import { PageHeader } from '@/components/ui';
import { tTrenServer } from '@/lib/i18n/ngonNguServer';
import { HoanTienScreen } from '@/features/tien';

/* Hàng chờ hoàn tiền (PAY-09) — server component mỏng, màn thật ở features/tien. */
export default async function Page() {
  const t = await tTrenServer();

  return (
    <div className="space-y-4 p-6">
      <PageHeader title={t('dcTien.hoan.trangTieuDe')} description={t('dcTien.hoan.trangMoTa')} />
      <HoanTienScreen />
    </div>
  );
}
