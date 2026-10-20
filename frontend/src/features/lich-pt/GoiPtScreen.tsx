'use client';

import { useState } from 'react';
import { CalendarPlus, History } from 'lucide-react';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { Button, Card, Drawer, Pill, QueryState, Table, Td, Th } from '@/components/ui';
import { useDebouncedValue } from '@/lib/hooks/useDebouncedValue';
import { fmtDate, fmtDateTime } from '@/lib/format';
import { cn } from '@/lib/utils';
import { BuoiDrawer, CauHinhNut, DatLichDialog, LichPtDau, TrangThaiPill, gio, type DatLichMacDinh } from './chung';
import { useDanhMucPt, useGoiPt, useLichSuGoi } from './hooks';
import type { GoiPt } from './types';

/* (29) Gói PT theo hội viên + số buổi còn lại.

   Số buổi KHÔNG lưu sẵn: tổng / đã dùng / còn lại tính từ sổ usage_ledger; "đang giữ" là các
   buổi đã đặt chưa diễn ra. Lịch sử mở sổ trừ buổi từng dòng (cấp, trừ, hoàn, điều chỉnh). */

export function GoiPtScreen() {
  const t = useT();
  const { current: scope } = useLocationScope();
  const locationId = scope === ALL_LOCATIONS ? undefined : scope;
  const dm = useDanhMucPt(locationId);
  const [tim, setTim] = useState('');
  const [hlvId, setHlvId] = useState('');
  const [tatCa, setTatCa] = useState(false);
  const search = useDebouncedValue(tim.trim(), 300);
  const q = useGoiPt({ locationId, search: search || undefined, hlvId: hlvId || undefined, tatCa });
  const [dat, setDat] = useState<DatLichMacDinh | null>(null);
  const [lichSu, setLichSu] = useState<GoiPt | null>(null);
  const coDat = Boolean(dm.data?.quyen.datLich);

  return (
    <div className="space-y-4">
      <LichPtDau tieuDe={t('lichPt.goi.tieuDe')} moTa={t('lichPt.goi.moTa')} phai={<CauHinhNut danhMuc={dm.data} locationId={locationId} />} />

      <div className="flex flex-wrap items-center gap-2">
        <input
          type="search"
          className="field h-9 w-full max-w-xs py-1.5 text-sm"
          placeholder={t('lichPt.goi.tim')}
          value={tim}
          onChange={(e) => setTim(e.target.value)}
        />
        <select className="field h-9 w-auto py-1.5 text-sm" aria-label={t('lichPt.locHlv')} value={hlvId} onChange={(e) => setHlvId(e.target.value)}>
          <option value="">{t('lichPt.moiHlv')}</option>
          {(dm.data?.hlv ?? []).map((h) => (
            <option key={h.id} value={h.id}>
              {h.hoTen}
            </option>
          ))}
        </select>
        <label className="inline-flex items-center gap-2 text-sm text-ink">
          <input type="checkbox" checked={tatCa} onChange={(e) => setTatCa(e.target.checked)} />
          {t('lichPt.goi.caGoiHet')}
        </label>
      </div>

      <Card className="p-0">
        <QueryState
          isLoading={q.isLoading}
          isError={q.isError}
          error={q.error}
          onRetry={() => void q.refetch()}
          isEmpty={(q.data?.length ?? 0) === 0}
          emptyText={t('lichPt.goi.trong')}
        >
          <Table>
            <thead>
              <tr>
                <Th>{t('lichPt.cot.khach')}</Th>
                <Th>{t('lichPt.cot.goi')}</Th>
                <Th>{t('lichPt.goi.hlvPhuTrach')}</Th>
                <Th>{t('lichPt.goi.soBuoi')}</Th>
                <Th>{t('lichPt.goi.hetHan')}</Th>
                {!locationId ? <Th>{t('lichPt.cot.clb')}</Th> : null}
                <Th align="right">{t('lichPt.cot.thaoTac')}</Th>
              </tr>
            </thead>
            <tbody>
              {q.data?.map((g) => (
                <tr key={`${g.entitlementId}-${g.participantId}`} className="hover:bg-brand-tint">
                  <Td>
                    <div className="font-medium text-ink">{g.khachTen}</div>
                    <div className="text-xs tabular-nums text-muted">{g.soDienThoai ?? g.maKhach ?? ''}</div>
                  </Td>
                  <Td>
                    <div className="whitespace-nowrap text-sm">{g.maGoi}</div>
                    <div className="flex items-center gap-1 text-xs text-muted">
                      {g.tenDichVu}
                      {g.trangThaiGoi !== 'active' ? <Pill tone={g.trangThaiGoi === 'frozen' ? 'warn' : 'default'} className="whitespace-nowrap">{t(`lichPt.goi.tt.${g.trangThaiGoi}`)}</Pill> : null}
                    </div>
                  </Td>
                  <Td className="whitespace-nowrap text-sm">{g.hlvPhuTrachTen ?? <span className="text-muted">{t('lichPt.chuaCoHlv')}</span>}</Td>
                  <Td className="min-w-48">
                    <SoBuoi g={g} />
                  </Td>
                  <Td className="whitespace-nowrap text-sm tabular-nums">{fmtDate(g.hetHan)}</Td>
                  {!locationId ? <Td className="whitespace-nowrap text-sm">{g.locationTen}</Td> : null}
                  <Td align="right">
                    <div className="flex justify-end gap-1">
                      {coDat && g.datDuoc ? (
                        <Button size="sm" onClick={() => setDat({ goi: g })}>
                          <CalendarPlus className="h-3.5 w-3.5" aria-hidden />
                          {t('lichPt.dat.nut')}
                        </Button>
                      ) : null}
                      <Button size="sm" variant="ghost" onClick={() => setLichSu(g)}>
                        <History className="h-3.5 w-3.5" aria-hidden />
                        {t('lichPt.goi.lichSu')}
                      </Button>
                    </div>
                  </Td>
                </tr>
              ))}
            </tbody>
          </Table>
        </QueryState>
      </Card>

      {dat ? <DatLichDialog danhMuc={dm.data} locationId={locationId} macDinh={dat} onClose={() => setDat(null)} /> : null}
      {lichSu ? <LichSuDrawer goi={lichSu} onClose={() => setLichSu(null)} /> : null}
    </div>
  );
}

/** Thanh số buổi: đã dùng · đang giữ · khả dụng / tổng. */
function SoBuoi({ g }: { g: GoiPt }) {
  const t = useT();
  if (g.khongGioiHan) return <span className="text-sm text-muted">{t('lichPt.khongGioiHan')}</span>;
  const tong = Math.max(1, (g.conLai ?? 0) + g.daDung);
  const pct = (n: number) => `${Math.max(0, Math.min(100, (n / tong) * 100))}%`;
  return (
    <div className="space-y-1">
      <div className="flex h-2 overflow-hidden rounded-full bg-pill-muted-bg">
        <div className="bg-muted" style={{ width: pct(g.daDung) }} />
        <div className="bg-warn" style={{ width: pct(g.dangGiu) }} />
        <div className="bg-ok" style={{ width: pct(g.khaDung ?? 0) }} />
      </div>
      <div className="text-xs tabular-nums text-muted">
        {t('lichPt.goi.dienGiai', { dung: g.daDung, giu: g.dangGiu, con: g.khaDung ?? 0, tong })}
      </div>
    </div>
  );
}

function LichSuDrawer({ goi, onClose }: { goi: GoiPt; onClose: () => void }) {
  const t = useT();
  const q = useLichSuGoi(goi.entitlementId, goi.participantId);
  const dm = useDanhMucPt(undefined);
  const [activeId, setActiveId] = useState<string | null>(null);
  const active = q.data?.buoi.find((b) => b.id === activeId) ?? null;
  return (
    <Drawer open onOpenChange={(o) => (!o ? onClose() : undefined)} title={`${goi.khachTen} · ${goi.maGoi}`} description={goi.tenDichVu}>
      <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
        <div className="space-y-5">
          {q.data ? <SoBuoi g={q.data.goi} /> : null}
          <section>
            <h3 className="mb-2 text-sm font-semibold text-ink">{t('lichPt.goi.soCai')}</h3>
            <ul className="divide-y divide-line rounded-card border border-line">
              {q.data?.soCai.map((d) => (
                <li key={d.id} className="flex items-start justify-between gap-3 px-3 py-2 text-sm">
                  <div className="min-w-0">
                    <div className="font-medium text-ink">{t(`lichPt.soCai.${d.loai}`)}</div>
                    <div className="text-xs text-muted">
                      {fmtDateTime(d.luc)} · {d.nguoiThucHien ?? ''}
                    </div>
                    {d.lyDo ? <div className="text-xs text-muted">{d.lyDo}</div> : null}
                  </div>
                  <span className={cn('shrink-0 font-semibold tabular-nums', d.soBuoi < 0 ? 'text-bad' : 'text-ok')}>
                    {d.soBuoi > 0 ? '+' : ''}
                    {d.soBuoi}
                  </span>
                </li>
              ))}
            </ul>
          </section>
          <section>
            <h3 className="mb-2 text-sm font-semibold text-ink">{t('lichPt.goi.cacBuoi')}</h3>
            {q.data?.buoi.length ? (
              <ul className="divide-y divide-line rounded-card border border-line">
                {q.data.buoi
                  .slice()
                  .reverse()
                  .map((b) => (
                    <li key={b.id}>
                      <button type="button" onClick={() => setActiveId(b.id)} className="flex w-full items-center justify-between gap-2 px-3 py-2 text-left text-sm hover:bg-brand-tint">
                        <span className="tabular-nums">
                          {fmtDate(b.batDau)} {gio(b.batDau)} · {b.hlvTen ?? '—'}
                        </span>
                        <TrangThaiPill b={b} />
                      </button>
                    </li>
                  ))}
              </ul>
            ) : (
              <p className="text-sm text-muted">{t('lichPt.goi.chuaCoBuoi')}</p>
            )}
          </section>
        </div>
      </QueryState>
      <BuoiDrawer b={active} danhMuc={dm.data} onClose={() => setActiveId(null)} />
    </Drawer>
  );
}
