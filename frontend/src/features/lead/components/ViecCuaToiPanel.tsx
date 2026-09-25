'use client';

import { useState } from 'react';
import { ChevronDown, ListChecks } from 'lucide-react';
import { QueryState } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { cn } from '@/lib/utils';
import { useViecCuaToi } from '../hooks/useLead';
import type { ViecCuaToi } from '../types';
import { DongViec } from './chi-tiet/ViecLead';

/* Việc cần làm giao cho chính mình, gom từ mọi lead (lead_tasks) — màn Làm việc
   của Sale/PT. Ba nhóm: Quá hạn · Hôm nay · Sắp tới (gồm việc chưa đặt hạn).
   Mặc định mở nhóm Quá hạn nếu có, không thì Hôm nay. Bấm tên khách mở chi
   tiết lead. */

type Nhom = keyof ViecCuaToi;
const NHOM: readonly Nhom[] = ['quaHan', 'homNay', 'sapToi'];

export function ViecCuaToiPanel({ now, onMoLead }: { now: Date; onMoLead: (leadId: string) => void }) {
  const t = useT();
  const q = useViecCuaToi();
  const [mo, setMo] = useState<boolean>(true);
  const [chon, setChon] = useState<Nhom | null>(null);
  const d = q.data;
  const tong = d ? d.quaHan.length + d.homNay.length + d.sapToi.length : 0;
  const nhomHienTai: Nhom = chon ?? (d?.quaHan.length ? 'quaHan' : d?.homNay.length ? 'homNay' : 'sapToi');
  const ds = d ? d[nhomHienTai] : [];

  return (
    <section className="rounded-card border border-line bg-surface">
      <button
        type="button"
        className="flex w-full items-center justify-between gap-2 px-3 py-2.5 text-left"
        aria-expanded={mo}
        onClick={() => setMo((x) => !x)}
      >
        <span className="flex items-center gap-2 text-sm font-semibold text-ink">
          <ListChecks className="h-4 w-4 text-brand" aria-hidden />
          {t('lead.viecCuaToi.tieuDe')}
          {d ? <span className="font-normal text-muted">({tong})</span> : null}
          {d?.quaHan.length ? (
            <span className="rounded-full bg-pill-bad-bg px-2 text-xs font-semibold text-pill-bad-fg">
              {t('lead.viecCuaToi.soQuaHan', { so: d.quaHan.length })}
            </span>
          ) : null}
        </span>
        <ChevronDown className={cn('h-4 w-4 text-muted transition-transform', mo && 'rotate-180')} aria-hidden />
      </button>
      {mo ? (
        <div className="border-t border-line px-3 pb-3 pt-2">
          <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
            {tong === 0 ? (
              <p className="py-2 text-sm text-muted">{t('lead.viecCuaToi.trong')}</p>
            ) : (
              <>
                <div role="tablist" className="mb-2 flex flex-wrap gap-1.5">
                  {NHOM.map((n) => (
                    <button
                      key={n}
                      type="button"
                      role="tab"
                      aria-selected={nhomHienTai === n}
                      onClick={() => setChon(n)}
                      className={cn(
                        'rounded-full border px-2.5 py-1 text-xs font-semibold',
                        nhomHienTai === n ? 'border-brand bg-brand-soft text-brand-ink' : 'border-line text-muted hover:text-ink',
                        n === 'quaHan' && d?.quaHan.length ? 'text-bad' : '',
                      )}
                    >
                      {t(`lead.viecCuaToi.${n}`)} · {d ? d[n].length : 0}
                    </button>
                  ))}
                </div>
                {ds.length ? (
                  <ul className="grid gap-1.5 lg:grid-cols-2">
                    {ds.map((v) => (
                      <DongViec key={v.id} v={v} now={now} hienKhach onMoLead={onMoLead} />
                    ))}
                  </ul>
                ) : (
                  <p className="py-2 text-sm text-muted">{t('lead.viecCuaToi.nhomTrong')}</p>
                )}
              </>
            )}
          </QueryState>
        </div>
      ) : null}
    </section>
  );
}
