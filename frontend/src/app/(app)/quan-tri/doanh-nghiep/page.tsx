import { PageHeader } from '@/components/ui';
import { tTrenServer } from '@/lib/i18n/ngonNguServer';
import { TenantScreen } from '@/features/quan-tri-tenant';

/* Server component mỏng: chỉ dựng khung, màn thật nằm trong features/. Quyền
   (quản trị nền tảng) kiểm ở màn + backend. */
export default async function Page() {
  const t = await tTrenServer();

  return (
    <div className="space-y-4 p-6">
      <PageHeader title={t('nav.quanTriTenant')} description={t('trang.quanTriTenantMoTa')} />
      <TenantScreen />
    </div>
  );
}
