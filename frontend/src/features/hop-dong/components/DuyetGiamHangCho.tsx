'use client';

import { useState } from 'react';
import { useT } from '@/components/shell/NgonNguProvider';
import { useSession } from '@/components/auth/SessionProvider';
import { QueryState } from '@/components/ui';
import type { TrangThaiDuyetGiam } from '../apiGiam';
import { useDuyetGiamList } from '../hooks/useDuyetGiam';
import { DuyetGiamThe } from './DuyetGiamThe';

/* Màn hàng chờ duyệt giảm tay (ORD-01) — /ban-hang/duyet-giam.
   Quản lý CLB (L1) / Ban điều hành (L2) thấy yêu cầu của CLB mình; người lập thấy yêu cầu do
   mình lập. Backend lọc phạm vi; màn chỉ chọn trạng thái và CLB. */

const LOC: readonly (TrangThaiDuyetGiam | 'tat-ca')[] = ['cho-duyet', 'da-duyet', 'tu-choi', 'da-huy', 'tat-ca'];

export function DuyetGiamHangCho() {
  const t = useT();
  const user = useSession();
  const [trangThai, setTrangThai] = useState<TrangThaiDuyetGiam | 'tat-ca'>('cho-duyet');
  const [locationId, setLocationId] = useState('');
  const q = useDuyetGiamList({ trangThai, locationId: locationId || undefined });
  const clb = user.locations ?? [];

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center gap-2">
        <select
          aria-label={t('dcGiam.locTrangThai')}
          className="rounded-control border border-line bg-surface px-3 py-2 text-sm text-ink"
          value={trangThai}
          onChange={(e) => setTrangThai(e.target.value as TrangThaiDuyetGiam | 'tat-ca')}
        >
          {LOC.map((s) => (
            <option key={s} value={s}>
              {t(s === 'tat-ca' ? 'dcGiam.tatCa' : `dcGiam.trangThai.${s}`)}
            </option>
          ))}
        </select>
        {clb.length > 1 ? (
          <select
            aria-label={t('dcGiam.locClb')}
            className="rounded-control border border-line bg-surface px-3 py-2 text-sm text-ink"
            value={locationId}
            onChange={(e) => setLocationId(e.target.value)}
          >
            <option value="">{t('dcGiam.moiClb')}</option>
            {clb.map((l) => (
              <option key={l.id} value={l.id}>
                {l.name}
              </option>
            ))}
          </select>
        ) : null}
      </div>
      <QueryState
        isLoading={q.isLoading}
        isError={q.isError}
        error={q.error}
        isEmpty={(q.data ?? []).length === 0}
        onRetry={() => void q.refetch()}
        emptyText={t('dcGiam.khongCoYeuCau')}
      >
        <div className="space-y-2">
          {(q.data ?? []).map((yc) => (
            <DuyetGiamThe key={yc.id} yc={yc} hienHopDong />
          ))}
        </div>
      </QueryState>
    </div>
  );
}
