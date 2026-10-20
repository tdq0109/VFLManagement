import { BienNhanTrang } from '@/features/tien';

/* Trang in biên nhận (PAY-08): nằm NGOÀI khu (app) để không có khung menu khi in. Phiên đăng
   nhập vẫn là cookie của trình duyệt — mọi lời gọi API đi qua /api như mọi màn khác. */
export default async function Page({ params }: { params: Promise<{ paymentId: string }> }) {
  const { paymentId } = await params;
  return <BienNhanTrang phieuThuId={paymentId} />;
}
