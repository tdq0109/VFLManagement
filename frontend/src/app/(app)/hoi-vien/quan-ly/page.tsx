import { PageHeader } from '@/components/ui';
import { tTrenServer } from '@/lib/i18n/ngonNguServer';
import { MembershipManagementScreen } from '@/features/hoi-vien';

export default async function Page() {
  const t = await tTrenServer();
  return (
    <div className="space-y-4 p-6">
      <PageHeader
        title={t('membership.management.title')}
        description={t('membership.management.description')}
      />
      <MembershipManagementScreen />
    </div>
  );
}
