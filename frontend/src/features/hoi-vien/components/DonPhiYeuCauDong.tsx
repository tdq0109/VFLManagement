'use client';

/* ORD-06 / BR-53: yêu cầu (tạm khoá, chuyển nhượng, gia hạn có phí) có đơn phí thì thay đổi chỉ
   áp dụng khi đơn đã thu đủ. Dòng này cho thấy còn phải thu bao nhiêu và dẫn tới màn Phí dịch vụ
   để thu — backend vẫn chặn áp dụng (FEE_NOT_PAID) dù ai bấm ở đâu. */

import Link from 'next/link';
import { Pill } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { money } from '@/lib/format';
import type { DonPhiYeuCau } from '../types';

export function DonPhiYeuCauDong({ phi }: { phi?: DonPhiYeuCau }) {
  const t = useT();
  if (!phi) return null;
  const daThuDu = phi.conPhaiThu <= 0;
  return (
    <div className="flex flex-wrap items-center gap-2 text-xs">
      <span className="text-muted">
        {t('membership.phi.don', { so: phi.soDon ?? phi.donId, tien: money(phi.tong) })}
      </span>
      {daThuDu ? (
        <Pill tone="ok">{t('membership.phi.daThuDu')}</Pill>
      ) : (
        <>
          <Pill tone="warn">{t('membership.phi.conPhaiThu', { tien: money(phi.conPhaiThu) })}</Pill>
          <Link href="/ban-hang/phi-dich-vu" className="font-semibold underline">
            {t('membership.phi.diThu')}
          </Link>
        </>
      )}
    </div>
  );
}
