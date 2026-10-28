import { redirect } from 'next/navigation';

/* Đường dẫn cũ (05/10) — bốn màn vận hành nay là tab của /lead/van-hanh. */
export default function Page() {
  redirect('/lead/van-hanh/lich-hen');
}
