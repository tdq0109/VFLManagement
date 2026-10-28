import { PageHeader } from '@/components/ui';
import { tTrenServer } from '@/lib/i18n/ngonNguServer';
import { LeadScreen } from '@/features/lead';

export default async function Page() {
  const t = await tTrenServer();

  return (
    <div className="space-y-4 p-6">
      <PageHeader
        title={t('nav.lead')}
        description={t('trang.leadMoTa')}
      />
      <LeadScreen />
    </div>
  );
}
