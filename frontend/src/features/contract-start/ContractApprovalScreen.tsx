'use client';

import { usePathname, useRouter, useSearchParams } from 'next/navigation';
import { ThanhTab } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useSession } from '@/components/auth/SessionProvider';
import { coQuyenBatKy } from '@/lib/auth/capabilities';
import { DiscountLimitsPanel } from '@/features/discount-limits';
import { DuyetGiamHangCho } from '@/features/hop-dong/components/DuyetGiamHangCho';
import { useDuyetGiamList } from '@/features/hop-dong/hooks/useDuyetGiam';
import { usePendingStartApprovals } from './hooks';
import { StartApprovalQueue } from './StartApprovalQueue';

/* One place for everything on a contract that waits for someone above the seller: manual discounts over the
   limit (ORD-01) and start dates further out than allowed (bug log row 16). Each tab shows only to whoever may
   decide it; the open tab is on the URL (?tab=). The bell opens the contract itself. */

const TABS = ['giam', 'ngay-bat-dau'] as const;
type Tab = (typeof TABS)[number];

export function ContractApprovalScreen() {
  const t = useT();
  const user = useSession();
  const router = useRouter();
  const pathname = usePathname();
  const params = useSearchParams();

  const discount = coQuyenBatKy(user, 'DISCOUNT_APPROVE_L1') || coQuyenBatKy(user, 'DISCOUNT_APPROVE_L2');
  const startDate = coQuyenBatKy(user, 'CONTRACT_START_APPROVE');
  const visible = TABS.filter((x) => (x === 'giam' ? discount : startDate));

  const discountCount = useDuyetGiamList({ trangThai: 'cho-duyet' }, discount);
  const startCount = usePendingStartApprovals(1, 20, startDate);

  const fromUrl = params.get('tab') as Tab | null;
  const tab: Tab = fromUrl && visible.includes(fromUrl) ? fromUrl : (visible[0] ?? 'giam');

  function choose(x: Tab) {
    const next = new URLSearchParams();
    if (x !== visible[0]) next.set('tab', x);
    const qs = next.toString();
    router.replace(qs ? `${pathname}?${qs}` : pathname, { scroll: false });
  }

  if (visible.length === 0) return null;

  return (
    <div className="space-y-4">
      <ThanhTab
        aria-label={t('contractApproval.tabs')}
        value={tab}
        onChange={choose}
        items={visible.map((x) => ({
          id: x,
          label: t(`contractApproval.tab.${x}`),
          dem: x === 'giam' ? discountCount.data?.length : startCount.data?.total,
        }))}
      />
      <div role="tabpanel" className="space-y-4">
        {tab === 'giam' ? (
          <>
            <DuyetGiamHangCho />
            <DiscountLimitsPanel />
          </>
        ) : null}
        {tab === 'ngay-bat-dau' ? (
          <>
            <p className="text-sm text-muted">{t('contractStart.queue.description')}</p>
            <StartApprovalQueue />
          </>
        ) : null}
      </div>
    </div>
  );
}
