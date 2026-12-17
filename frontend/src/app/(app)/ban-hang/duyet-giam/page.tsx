import { PageHeader } from '@/components/ui';
import { tTrenServer } from '@/lib/i18n/ngonNguServer';
import { ContractApprovalScreen } from '@/features/contract-start';

/* Duyệt hợp đồng: giảm tay vượt hạn mức (ORD-01) + ngày bắt đầu xa quá 30 ngày (sổ lỗi dòng 16).
   Server component mỏng — mọi tương tác nằm trong <ContractApprovalScreen> (client). */
export default async function Page() {
  const t = await tTrenServer();

  return (
    <div className="space-y-4 p-6">
      <PageHeader title={t('contractApproval.title')} description={t('contractApproval.description')} />
      <ContractApprovalScreen />
    </div>
  );
}
