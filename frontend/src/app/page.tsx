import { redirect } from 'next/navigation';
import { TRANG_MAC_DINH } from '@/components/shell/navigation';

export default function Page() {
  redirect(TRANG_MAC_DINH);
}
