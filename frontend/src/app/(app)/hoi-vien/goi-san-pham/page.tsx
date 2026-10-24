import { redirect } from 'next/navigation';

/* Màn "Gói sản phẩm" cũ (đợt Hội viên 09/2026) đã gộp vào màn Sản phẩm: phiên bản giá, CLB được
   bán, phí dịch vụ đều quản lý ở /san-pham. Giữ đường dẫn để link / bookmark cũ không 404. */
export default function Page() {
  redirect('/san-pham');
}
