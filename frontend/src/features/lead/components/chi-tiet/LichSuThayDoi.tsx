'use client';

import { useMemo } from 'react';
import { ArrowRight } from 'lucide-react';
import { QueryState } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDateTime } from '@/lib/format';
import { khoaNhan } from '../../hoSoMoRong';
import { useLichSuThayDoi } from '../../hooks/useLead';
import type { ThayDoiTruong } from '../../types';

/* Lịch sử thay đổi hồ sơ (theo CRM v14): ai, lúc nào, ô nào, từ gì sang gì.
   Giá trị backend trả đã là chữ đọc được (tên nguồn, tên CLB, "Nam"…) nên hiện
   nguyên văn. Đổi bước / giao sale / hoạt động nằm ở Dòng thời gian, không lặp
   lại ở đây. Một lần lưu đổi nhiều ô gom thành một nhóm. */

interface Nhom {
  khoa: string;
  luc: string;
  nguoi?: string;
  dong: ThayDoiTruong[];
}

export function LichSuThayDoi({ leadId }: { leadId: string }) {
  const t = useT();
  const q = useLichSuThayDoi(leadId, true);

  const nhom = useMemo(() => {
    const out: Nhom[] = [];
    for (const d of q.data ?? []) {
      const khoa = d.id.split('-')[0] ?? d.id;
      const cuoi = out[out.length - 1];
      if (cuoi && cuoi.khoa === khoa) cuoi.dong.push(d);
      else out.push({ khoa, luc: d.luc, nguoi: d.nguoiThucHien, dong: [d] });
    }
    return out;
  }, [q.data]);

  return (
    <QueryState
      isLoading={q.isLoading}
      isError={q.isError}
      error={q.error}
      onRetry={() => void q.refetch()}
      isEmpty={nhom.length === 0}
      emptyText={t('lead.ls.trong')}
    >
      <ol className="space-y-3">
        {nhom.map((n) => (
          <li key={n.khoa} className="rounded-control border border-line bg-surface px-3 py-2">
            <p className="mb-1.5 text-[11px] text-muted">
              {fmtDateTime(n.luc)} · {n.nguoi ?? t('lead.ls.heThong')}
            </p>
            <ul className="space-y-1">
              {n.dong.map((d) => (
                <li key={d.id} className="text-sm text-ink">
                  <span className="font-medium">{t(khoaNhan(d.truong))}:</span>{' '}
                  <span className="text-muted line-through decoration-muted/50">{d.cu ?? t('lead.ls.trongGiaTri')}</span>
                  <ArrowRight className="mx-1 inline h-3 w-3 text-muted" aria-hidden />
                  <b className="font-semibold">{d.moi ?? t('lead.ls.trongGiaTri')}</b>
                </li>
              ))}
            </ul>
          </li>
        ))}
      </ol>
    </QueryState>
  );
}
