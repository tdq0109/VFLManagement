import { PageHeader } from '@/components/ui';
import { tTrenServer } from '@/lib/i18n/ngonNguServer';
import { MyHrScreen } from '@/features/my-hr';

/* "Của tôi" (S-08): thin server component, the screen lives in features/my-hr. */
export default async function Page() {
  const t = await tTrenServer();

  return (
    <div className="space-y-4 p-6">
      <PageHeader title={t('nav.me')} description={t('myHr.pageHint')} />
      <MyHrScreen />
    </div>
  );
}
