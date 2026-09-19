import { PageHeader } from '@/components/ui';
import { ProductPackageManagementScreen } from '@/features/hoi-vien';
import { tTrenServer } from '@/lib/i18n/ngonNguServer';

export default async function Page() {
  const t = await tTrenServer();
  return <div className="space-y-4 p-6"><PageHeader title={t('catalog.title')} description={t('catalog.description')} /><ProductPackageManagementScreen /></div>;
}
