import { PageHeader } from '@/components/ui';
import { tTrenServer } from '@/lib/i18n/ngonNguServer';
import { HoiVienScreen } from '@/features/hoi-vien';

/* Server component mỏng — chỉ dựng khung tĩnh. Toàn bộ tương tác nằm trong
   <HoiVienScreen> (client).

   KHÔNG còn nhận `customerId` từ query string. Tham số đó chỉ để mở sẵn form tạo hồ sơ hội
   viên thủ công; từ quyết định nghiệp vụ 24/09 (hội viên chỉ sinh từ hợp đồng) form ấy không
   còn, nên giữ lại tham số là giữ một deep link dẫn tới chỗ không có gì. */
export default async function Page() {
  const t = await tTrenServer();

  return (
    <div className="space-y-4 p-6">
      <PageHeader
        title={t('nav.hoiVien')}
        description={t('trang.hoiVienMoTa')}
      />
      <HoiVienScreen />
    </div>
  );
}
