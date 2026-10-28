'use client';

import { useMemo, useState } from 'react';
import { ChevronLeft, ChevronRight } from 'lucide-react';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { Button, Card, QueryState, Table, Td, Th } from '@/components/ui';
import { addDays, fmtDate, mondayOf, toIsoDate } from '@/lib/format';
import { cn } from '@/lib/utils';
import { LeadDetailDrawer } from '../components/LeadDetailDrawer';
import { useDanhMucLead } from '../hooks/useLead';
import { LoaiMuc, ThaoTacNhanh, TrangThaiMuc, VanHanhDau, gio, mauMuc } from './chung';
import { useLich } from './hooks';
import type { LoaiLich, MucLich } from './types';

/* (14) Lịch hẹn khách hàng — xem theo tuần hoặc ngày.

   Gộp hai nguồn: lịch hẹn tư vấn (consultation_appointments) và buổi tập thử (bookings
   is_trial). Lọc theo CLB (thanh trên cùng), nhân viên (tư vấn / HLV) và loại. Bấm một thẻ
   mở chi tiết lead; ở chế độ ngày có sẵn nút "Khách đến" / kết quả tập thử. */

type CheDo = 'tuan' | 'ngay';

const THU = ['t2', 't3', 't4', 't5', 't6', 't7', 'cn'] as const;

export function LichHenScreen() {
  const t = useT();
  const { current: scope } = useLocationScope();
  const locationId = scope === ALL_LOCATIONS ? undefined : scope;
  const danhMuc = useDanhMucLead(locationId);

  const [cheDo, setCheDo] = useState<CheDo>('tuan');
  const [moc, setMoc] = useState(() => new Date());
  const [loai, setLoai] = useState<LoaiLich | ''>('');
  const [nhanVienId, setNhanVienId] = useState('');
  const [anHuy, setAnHuy] = useState(true);
  const [activeId, setActiveId] = useState<string | null>(null);

  const dau = cheDo === 'tuan' ? mondayOf(moc) : new Date(moc.getFullYear(), moc.getMonth(), moc.getDate());
  const soNgay = cheDo === 'tuan' ? 7 : 1;
  const ngays = Array.from({ length: soNgay }, (_, i) => addDays(dau, i));
  const tuNgay = toIsoDate(dau);
  const denNgay = toIsoDate(addDays(dau, soNgay - 1));

  const q = useLich({ tuNgay, denNgay, locationId, nhanVienId: nhanVienId || undefined, loai: loai || undefined });

  const nhanVien = useMemo(() => {
    const m = new Map<string, string>();
    [...(danhMuc.data?.sale ?? []), ...(danhMuc.data?.hlv ?? [])].forEach((n) => m.set(n.id, n.hoTen));
    return [...m.entries()].sort((a, b) => a[1].localeCompare(b[1], 'vi'));
  }, [danhMuc.data]);

  const items = useMemo(
    () =>
      (q.data ?? []).filter((m) => !anHuy || (m.trangThai !== 'cancelled' && m.trangThai !== 'rescheduled')),
    [q.data, anHuy],
  );
  const theoNgay = useMemo(() => {
    const m = new Map<string, MucLich[]>();
    for (const muc of items) {
      const k = toIsoDate(new Date(muc.batDau));
      m.set(k, [...(m.get(k) ?? []), muc]);
    }
    return m;
  }, [items]);

  const homNay = toIsoDate(new Date());

  function lui(buoc: number) {
    setMoc((d) => addDays(d, buoc * soNgay));
  }

  return (
    <div className="space-y-4">
      <VanHanhDau tieuDe={t('vanHanh.lich.tieuDe')} moTa={t('vanHanh.lich.moTa')} />

      <div className="flex flex-wrap items-center gap-2">
        <div className="inline-flex rounded-control border border-line bg-surface p-0.5">
          {(['tuan', 'ngay'] as const).map((c) => (
            <button
              key={c}
              type="button"
              aria-pressed={cheDo === c}
              onClick={() => setCheDo(c)}
              className={cn(
                'rounded-control px-3 py-1 text-sm font-medium',
                cheDo === c ? 'bg-brand text-white' : 'text-muted hover:text-ink',
              )}
            >
              {t(`vanHanh.lich.cheDo.${c}`)}
            </button>
          ))}
        </div>
        <div className="inline-flex items-center gap-1">
          <Button size="sm" variant="ghost" aria-label={t('vanHanh.lich.truoc')} onClick={() => lui(-1)}>
            <ChevronLeft className="h-4 w-4" aria-hidden />
          </Button>
          <Button size="sm" variant="ghost" onClick={() => setMoc(new Date())}>
            {t('vanHanh.homNay')}
          </Button>
          <Button size="sm" variant="ghost" aria-label={t('vanHanh.lich.sau')} onClick={() => lui(1)}>
            <ChevronRight className="h-4 w-4" aria-hidden />
          </Button>
        </div>
        <input
          type="date"
          className="field h-9 w-auto py-1.5 text-sm"
          aria-label={t('vanHanh.lich.chonNgay')}
          value={toIsoDate(moc)}
          onChange={(e) => {
            const [y, mo, d] = e.target.value.split('-').map(Number);
            if (y && mo && d) setMoc(new Date(y, mo - 1, d));
          }}
        />
        <span className="text-sm font-semibold text-ink">
          {cheDo === 'tuan' ? `${fmtDate(ngays[0])} – ${fmtDate(ngays[6])}` : fmtDate(ngays[0])}
        </span>
        <div className="ml-auto flex flex-wrap items-center gap-2">
          <select
            className="field h-9 w-auto py-1.5 text-sm"
            aria-label={t('vanHanh.lich.locLoai')}
            value={loai}
            onChange={(e) => setLoai(e.target.value as LoaiLich | '')}
          >
            <option value="">{t('vanHanh.lich.moiLoai')}</option>
            <option value="hen">{t('vanHanh.loai.hen')}</option>
            <option value="tap-thu">{t('vanHanh.loai.tapThu')}</option>
          </select>
          <select
            className="field h-9 w-auto py-1.5 text-sm"
            aria-label={t('vanHanh.lich.locNhanVien')}
            value={nhanVienId}
            onChange={(e) => setNhanVienId(e.target.value)}
          >
            <option value="">{t('vanHanh.lich.moiNhanVien')}</option>
            {nhanVien.map(([id, ten]) => (
              <option key={id} value={id}>
                {ten}
              </option>
            ))}
          </select>
          <label className="inline-flex items-center gap-2 text-sm text-ink">
            <input type="checkbox" checked={anHuy} onChange={(e) => setAnHuy(e.target.checked)} />
            {t('vanHanh.lich.anHuy')}
          </label>
        </div>
      </div>

      <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
        {cheDo === 'tuan' ? (
          <div className="grid grid-cols-1 gap-2 md:grid-cols-7">
            {ngays.map((d, i) => {
              const k = toIsoDate(d);
              const ds = theoNgay.get(k) ?? [];
              return (
                <Card key={k} className={cn('flex min-h-40 flex-col gap-2 p-2', k === homNay && 'ring-1 ring-brand')}>
                  <button
                    type="button"
                    className="flex items-baseline justify-between text-left"
                    onClick={() => {
                      setMoc(d);
                      setCheDo('ngay');
                    }}
                  >
                    <span className={cn('text-xs font-semibold uppercase', k === homNay ? 'text-brand' : 'text-muted')}>
                      {t(`vanHanh.thu.${THU[i]}`)} {String(d.getDate()).padStart(2, '0')}/{String(d.getMonth() + 1).padStart(2, '0')}
                    </span>
                    <span className="text-xs tabular-nums text-muted">{ds.length || ''}</span>
                  </button>
                  {ds.map((m) => (
                    <TheLich key={`${m.loai}-${m.id}`} muc={m} hienClb={!locationId} onOpen={setActiveId} />
                  ))}
                </Card>
              );
            })}
          </div>
        ) : (
          <Card className="p-0">
            {items.length === 0 ? (
              <p className="p-6 text-center text-sm text-muted">{t('vanHanh.lich.trong')}</p>
            ) : (
              <Table>
                <thead>
                  <tr>
                    <Th>{t('vanHanh.cot.gio')}</Th>
                    <Th>{t('vanHanh.cot.khach')}</Th>
                    <Th>{t('vanHanh.cot.loai')}</Th>
                    <Th>{t('vanHanh.cot.nhanVien')}</Th>
                    {!locationId ? <Th>{t('vanHanh.cot.clb')}</Th> : null}
                    <Th>{t('vanHanh.cot.trangThai')}</Th>
                    <Th align="right">{t('vanHanh.cot.thaoTac')}</Th>
                  </tr>
                </thead>
                <tbody>
                  {items.map((m) => (
                    <tr key={`${m.loai}-${m.id}`} className="hover:bg-brand-tint">
                      <Td className="whitespace-nowrap tabular-nums">
                        {gio(m.batDau)}–{gio(m.ketThuc)}
                      </Td>
                      <Td>
                        <button type="button" className="text-left" onClick={() => setActiveId(m.leadId)}>
                          <div className="font-medium text-ink hover:text-brand">{m.khachTen}</div>
                          <div className="text-xs tabular-nums text-muted">{m.soDienThoai ?? '—'}</div>
                        </button>
                      </Td>
                      <Td>
                        <LoaiMuc muc={m} />
                        {m.ghiChu ? <div className="line-clamp-1 text-xs text-muted">{m.ghiChu}</div> : null}
                      </Td>
                      <Td className="text-sm">{m.nhanVienTen ?? '—'}</Td>
                      {!locationId ? <Td className="text-sm">{m.locationTen}</Td> : null}
                      <Td>
                        <TrangThaiMuc muc={m} />
                      </Td>
                      <Td align="right">
                        <ThaoTacNhanh muc={m} onMoLead={setActiveId} />
                      </Td>
                    </tr>
                  ))}
                </tbody>
              </Table>
            )}
          </Card>
        )}
      </QueryState>

      <LeadDetailDrawer leadId={activeId} onClose={() => setActiveId(null)} danhMuc={danhMuc.data} onMoLead={setActiveId} />
    </div>
  );
}

function TheLich({ muc, hienClb, onOpen }: { muc: MucLich; hienClb: boolean; onOpen: (id: string) => void }) {
  return (
    <button
      type="button"
      onClick={() => onOpen(muc.leadId)}
      className={cn(
        'flex flex-col gap-0.5 rounded-control border border-line border-l-4 bg-surface px-2 py-1.5 text-left hover:bg-brand-tint',
        mauMuc(muc),
        (muc.trangThai === 'cancelled' || muc.trangThai === 'rescheduled') && 'opacity-60',
      )}
    >
      <span className="text-xs font-semibold tabular-nums text-ink">
        {gio(muc.batDau)}–{gio(muc.ketThuc)}
      </span>
      <span className="truncate text-sm font-medium text-ink">{muc.khachTen}</span>
      <LoaiMuc muc={muc} gon />
      <span className="flex items-center justify-between gap-1">
        <span className="truncate text-xs text-muted">{muc.nhanVienTen ?? ''}{hienClb ? ` · ${muc.locationTen}` : ''}</span>
        <TrangThaiMuc muc={muc} />
      </span>
    </button>
  );
}
