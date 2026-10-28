'use client';

import { useMemo } from 'react';
import { Pill, QueryState } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDate } from '@/lib/format';
import { useDonNghi, useSoDuNghi } from '../../hooks/useNhanSu';
import { soNgay } from '../../nhanSu';
import type { TrangThaiDon } from '../../nhanSuTypes';
import { DaiSo } from '../nhan-su/BangSo';

/* Tab "Nghỉ phép" của hồ sơ: dải số (phép năm còn / đã dùng / công bù) và tối
   đa 10 đơn gần nhất. Duyệt, tạo đơn, ghi công bù làm ở khu "Nghỉ & OFF" —
   tab này chỉ để xem nhanh khi đang mở hồ sơ một người. */

const SO_DON = 10;

const TONE: Record<TrangThaiDon, 'default' | 'ok' | 'warn' | 'bad'> = {
  requested: 'warn',
  approved: 'ok',
  rejected: 'bad',
  cancelled: 'default',
};

export function TabNghiPhep({ nhanVienId }: { nhanVienId: string }) {
  const t = useT();
  const soDu = useSoDuNghi(nhanVienId);
  const don = useDonNghi({ nhanVienId });

  const ganDay = useMemo(
    () => [...(don.data ?? [])].sort((a, b) => b.tuNgay.localeCompare(a.tuNgay)).slice(0, SO_DON),
    [don.data],
  );

  const sd = soDu.data;
  const congBu = sd ? (sd.congBu > 0 ? `+${soNgay(sd.congBu)}` : soNgay(sd.congBu)) : '';

  return (
    <div className="space-y-4">
      <QueryState isLoading={soDu.isLoading} isError={soDu.isError} error={soDu.error} onRetry={() => void soDu.refetch()}>
        {sd ? (
          <DaiSo
            className="sm:grid-cols-3"
            o={[
              {
                nhan: t('nhanSu.ds.phepConLai'),
                giaTri: `${soNgay(sd.phepNamConLai)}/${soNgay(sd.phepNamTong)}`,
                noiBat: true,
              },
              { nhan: t('nhanSu.ds.phepDaDung'), giaTri: t('nhanSu.chung.ngay', { so: soNgay(sd.phepNamDaDung) }) },
              { nhan: t('nhanSu.ds.congBu'), giaTri: congBu, phu: t('nhanSu.ds.congBuPhu') },
            ]}
          />
        ) : null}
      </QueryState>

      <section className="space-y-1.5">
        <h3 className="text-xs font-semibold uppercase tracking-wide text-muted">{t('nhanSu.ds.donGanDay')}</h3>
        <QueryState
          isLoading={don.isLoading}
          isError={don.isError}
          error={don.error}
          isEmpty={don.data !== undefined && ganDay.length === 0}
          emptyText={t('nhanSu.ds.chuaCoDon')}
          onRetry={() => void don.refetch()}
        >
          <ul className="divide-y divide-line rounded-card border border-line">
            {ganDay.map((d) => (
              <li key={d.id} className="flex flex-wrap items-center gap-x-3 gap-y-1 px-3 py-2 text-sm">
                <span className="w-44 shrink-0 tabular-nums text-ink">
                  {d.tuNgay === d.denNgay ? fmtDate(d.tuNgay) : `${fmtDate(d.tuNgay)} → ${fmtDate(d.denNgay)}`}
                </span>
                <span className="min-w-0 flex-1 text-muted">{t(`nhanSu.loaiNghi.${d.loai}`)}</span>
                <span className="tabular-nums text-muted">{t('nhanSu.chung.ngay', { so: soNgay(d.soNgay) })}</span>
                <Pill tone={TONE[d.trangThai]}>{t(`nhanSu.trangThaiDon.${d.trangThai}`)}</Pill>
              </li>
            ))}
          </ul>
        </QueryState>
      </section>
    </div>
  );
}
