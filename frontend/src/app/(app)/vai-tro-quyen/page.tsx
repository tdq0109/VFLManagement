import { PageHeader } from '@/components/ui';
import { tTrenServer } from '@/lib/i18n/ngonNguServer';
import { VaiTroQuyenScreen } from '@/features/vai-tro-quyen';

/* Server component mỏng: chỉ dựng khung. Không chặn quyền ở đây — backend từ chối mọi lời gọi khi
   thiếu ROLE_PERMISSION_MANAGE, và màn hiện đúng lỗi đó. */
export default async function Page() {
  const t = await tTrenServer();

  return (
    <div className="space-y-4 p-6">
      <PageHeader title={t('nav.vaiTroQuyen')} description={t('trang.vaiTroQuyenMoTa')} />
      <VaiTroQuyenScreen />
    </div>
  );
}
