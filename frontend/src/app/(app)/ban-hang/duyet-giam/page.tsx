import { PageHeader } from '@/components/ui';
import { tTrenServer } from '@/lib/i18n/ngonNguServer';
import { DuyetGiamHangCho } from '@/features/hop-dong/components/DuyetGiamHangCho';
import { DiscountLimitsPanel } from '@/features/discount-limits';

/* Hàng chờ duyệt giảm tay vượt hạn mức (ORD-01, RV-T25) — đợt C.
   Server component mỏng — mọi tương tác nằm trong <DuyetGiamHangCho> (client). */
export default async function Page() {
  const t = await tTrenServer();

  return (
    <div className="space-y-4 p-6">
      <PageHeader title={t('dcGiam.tieuDeTrang')} description={t('dcGiam.trangMoTa')} />
      <DiscountLimitsPanel />
      <DuyetGiamHangCho />
    </div>
  );
}
