import { redirect } from 'next/navigation';

/* Mục menu "Lịch PT" mở tab Buổi hôm nay — việc hằng ngày của lễ tân và HLV. */
export default function Page() {
  redirect('/lich-pt/hom-nay');
}
