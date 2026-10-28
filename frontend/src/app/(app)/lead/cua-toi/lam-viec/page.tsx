import { ViecCuaToiScreen, laViecSale } from '@/features/lead';

/* ?viec=hen-hom-nay | lead-moi | qua-han | cho-chot | chua-co-so mở thẳng tab
   tương ứng — thẻ "Việc hôm nay" ở màn Hiệu suất của tôi dẫn vào đây. */
export default async function Page({ searchParams }: { searchParams: Promise<{ viec?: string }> }) {
  const { viec } = await searchParams;

  return (
    <div className="p-6">
      <ViecCuaToiScreen key={viec ?? 'tat-ca'} viecBanDau={laViecSale(viec) ? viec : 'tat-ca'} />
    </div>
  );
}
