import { PageHeader } from '@/components/ui';
import { tTrenServer } from '@/lib/i18n/ngonNguServer';
import { ContractImportScreen } from '@/features/contract-import';

/* Contract import from the "DOANH SỐ" sheet. Thin server component; the screen lives in features/contract-import. */
export default async function Page() {
  const t = await tTrenServer();

  return (
    <div className="space-y-4 p-6 max-md:p-4">
      <PageHeader title={t('contractImport.pageTitle')} description={t('contractImport.pageHint')} />
      <ContractImportScreen />
    </div>
  );
}
