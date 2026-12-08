import { PageHeader } from '@/components/ui';
import { tTrenServer } from '@/lib/i18n/ngonNguServer';
import { MobileHomeScreen } from '@/features/mobile-home';

/* Start page of the installed Mobile app (manifest start_url). Thin server component; the screen lives in
   features/mobile-home. */
export default async function Page() {
  const t = await tTrenServer();

  return (
    <div className="space-y-4 p-6 max-md:p-4">
      <PageHeader title={t('mobile.title')} description={t('mobile.hint')} />
      <MobileHomeScreen />
    </div>
  );
}
