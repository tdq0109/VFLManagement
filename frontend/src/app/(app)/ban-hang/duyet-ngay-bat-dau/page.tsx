import { PageHeader } from '@/components/ui';
import { tTrenServer } from '@/lib/i18n/ngonNguServer';
import { StartApprovalQueue } from '@/features/contract-start';

/* Start dates waiting for a director (bug log row 16). Thin server component. */
export default async function Page() {
  const t = await tTrenServer();
  return (
    <div className="space-y-4 p-6">
      <PageHeader title={t('contractStart.queue.title')} description={t('contractStart.queue.description')} />
      <StartApprovalQueue />
    </div>
  );
}
