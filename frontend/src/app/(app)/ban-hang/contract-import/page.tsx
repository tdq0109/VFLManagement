import { redirect } from 'next/navigation';

/* 16/12/2026: the contract import moved to a button on the Contracts screen; old links land there. */
export default function Page() {
  redirect('/ban-hang/hop-dong');
}
