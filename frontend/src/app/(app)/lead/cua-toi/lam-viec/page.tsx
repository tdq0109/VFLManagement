import { ViecCuaToiScreen, laViecSale } from '@/features/lead';

/* ?viec=hen-hom-nay | lead-moi | qua-han | cho-chot | chua-co-so mở thẳng tab
   tương ứng — thẻ "Việc hôm nay" ở màn Hiệu suất của tôi dẫn vào đây.
   ?phan=sap-het-han mở thẳng tab Gói sắp hết hạn (01/11). */
export default async function Page({
  searchParams,
}: {
  searchParams: Promise<{ viec?: string; phan?: string }>;
}) {
  const { viec, phan } = await searchParams;
  const phanBanDau = phan === 'sap-het-han' ? 'sap-het-han' : 'lead';

  return (
    <div className="p-6">
      <ViecCuaToiScreen
        key={`${phanBanDau}-${viec ?? 'tat-ca'}`}
        viecBanDau={laViecSale(viec) ? viec : 'tat-ca'}
        phanBanDau={phanBanDau}
      />
    </div>
  );
}
