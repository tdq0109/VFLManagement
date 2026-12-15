import { PageHeader } from '@/components/ui';
import { tTrenServer } from '@/lib/i18n/ngonNguServer';
import { WorkLogScreen } from '@/features/work-log';

/* Daily plan and work log of the signed-in employee. Thin server component; the screen lives in features/work-log. */
export default async function Page() {
  const t = await tTrenServer();

  return (
    <div className="space-y-4 p-6 max-md:p-4">
      <PageHeader title={t('workLog.pageTitle')} description={t('workLog.pageHint')} />
      <WorkLogScreen />
    </div>
  );
}
