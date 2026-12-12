import { PageHeader } from '@/components/ui';
import { tTrenServer } from '@/lib/i18n/ngonNguServer';
import { TeamWorkLogScreen } from '@/features/work-log';

/* Team work log for managers (HR_VIEW). Thin server component; the screen lives in features/work-log. */
export default async function Page() {
  const t = await tTrenServer();

  return (
    <div className="space-y-4 p-6 max-md:p-4">
      <PageHeader title={t('workLog.team.pageTitle')} description={t('workLog.team.pageHint')} />
      <TeamWorkLogScreen />
    </div>
  );
}
