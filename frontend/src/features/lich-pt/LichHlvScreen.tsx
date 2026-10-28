'use client';

import { useMemo, useState } from 'react';
import Link from 'next/link';
import { CalendarClock, ChevronLeft, ChevronRight, Plus, Search } from 'lucide-react';
import { useSession } from '@/components/auth/SessionProvider';
import { hasMinRole } from '@/lib/auth/permissions';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { Button, Card, QueryState } from '@/components/ui';
import { addDays, fmtDate, mondayOf, toIsoDate } from '@/lib/format';
import { cn } from '@/lib/utils';
import { BuoiDrawer, CauHinhNut, DatLichDialog, LichPtDau, TrangThaiPill, gio, mauBuoi, type DatLichMacDinh } from './chung';
import { useDanhMucPt, useLichPt } from './hooks';
import { KhungTrongDialog } from './KhungTrongDialog';
import type { BuoiPt, Khoang } from './types';

/* (32, 33) Lịch HLV — tuần hoặc ngày.

   Tuần: 7 cột ngày, mỗi buổi một thẻ. Ngày: lưới giờ 06:00–22:00, mỗi HLV một cột — nền xanh
   nhạt là ca làm (employee_shifts), nền xám là việc bận khác (tư vấn, nghỉ, lớp). Bấm vào chỗ
   trống trong cột HLV để đặt lịch đúng giờ đó (chỉ người có quyền đặt). */

type CheDo = 'tuan' | 'ngay';
const GIO_DAU = 6;
const GIO_CUOI = 22;
const PX_GIO = 56;
const THU = ['t2', 't3', 't4', 't5', 't6', 't7', 'cn'] as const;

export function LichHlvScreen() {
  const t = useT();
  const actor = useSession();
  const { current: scope } = useLocationScope();
  const locationId = scope === ALL_LOCATIONS ? undefined : scope;
  const dm = useDanhMucPt(locationId);

  const [cheDo, setCheDo] = useState<CheDo>('ngay');
  const [moc, setMoc] = useState(() => new Date());
  const [hlvChon, setHlvChon] = useState<string | null>(null);
  const [activeId, setActiveId] = useState<string | null>(null);
  const [dat, setDat] = useState<DatLichMacDinh | null>(null);
  const [moKhung, setMoKhung] = useState(false);

  /* HLV đăng nhập mặc định xem lịch của chính mình. */
  const toi = dm.data?.quyen.toiLaHlvId;
  const laHlv = Boolean(toi && dm.data?.hlv.some((h) => h.id === toi));
  const hlvId = hlvChon ?? (laHlv ? toi : '') ?? '';

  const dau = cheDo === 'tuan' ? mondayOf(moc) : new Date(moc.getFullYear(), moc.getMonth(), moc.getDate());
  const soNgay = cheDo === 'tuan' ? 7 : 1;
  const ngays = Array.from({ length: soNgay }, (_, i) => addDays(dau, i));
  const q = useLichPt({ tuNgay: toIsoDate(dau), denNgay: toIsoDate(addDays(dau, soNgay - 1)), locationId, hlvId: hlvId || undefined });

  const buoi = useMemo(() => (q.data?.buoi ?? []).filter((b) => b.trangThai !== 'cancelled'), [q.data]);
  const active = q.data?.buoi.find((b) => b.id === activeId) ?? null;
  const homNay = toIsoDate(new Date());
  const coDat = Boolean(dm.data?.quyen.datLich);
  const dsHlv = (dm.data?.hlv ?? []).filter((h) => !hlvId || h.id === hlvId);

  return (
    <div className="space-y-4">
      <LichPtDau
        tieuDe={t('lichPt.lich.tieuDe')}
        moTa={t('lichPt.lich.moTa')}
        phai={
          <>
            <CauHinhNut danhMuc={dm.data} locationId={locationId} />
            {hasMinRole(actor, 'leader') ? (
              <Link href="/nhan-vien?khu=xep-ca" className="inline-flex h-8 items-center gap-1.5 rounded-control px-3 text-sm font-medium text-ink hover:bg-brand-tint">
                <CalendarClock className="h-4 w-4" aria-hidden />
                {t('lichPt.xepCa')}
              </Link>
            ) : null}
            <Button size="sm" variant="ghost" onClick={() => setMoKhung(true)} disabled={!dm.data}>
              <Search className="h-4 w-4" aria-hidden />
              {t('lichPt.khung.nut')}
            </Button>
            {coDat ? (
              <Button size="sm" onClick={() => setDat({})}>
                <Plus className="h-4 w-4" aria-hidden />
                {t('lichPt.dat.nut')}
              </Button>
            ) : null}
          </>
        }
      />

      <div className="flex flex-wrap items-center gap-2">
        <div className="inline-flex rounded-control border border-line bg-surface p-0.5">
          {(['ngay', 'tuan'] as const).map((c) => (
            <button
              key={c}
              type="button"
              aria-pressed={cheDo === c}
              onClick={() => setCheDo(c)}
              className={cn('rounded-control px-3 py-1 text-sm font-medium', cheDo === c ? 'bg-brand text-white' : 'text-muted hover:text-ink')}
            >
              {t(`lichPt.cheDo.${c}`)}
            </button>
          ))}
        </div>
        <Button size="sm" variant="ghost" aria-label={t('lichPt.truoc')} onClick={() => setMoc((d) => addDays(d, -soNgay))}>
          <ChevronLeft className="h-4 w-4" aria-hidden />
        </Button>
        <Button size="sm" variant="ghost" onClick={() => setMoc(new Date())}>
          {t('lichPt.homNay')}
        </Button>
        <Button size="sm" variant="ghost" aria-label={t('lichPt.sau')} onClick={() => setMoc((d) => addDays(d, soNgay))}>
          <ChevronRight className="h-4 w-4" aria-hidden />
        </Button>
        <input
          type="date"
          className="field h-9 w-auto py-1.5 text-sm"
          aria-label={t('lichPt.chonNgay')}
          value={toIsoDate(moc)}
          onChange={(e) => {
            const [y, m, d] = e.target.value.split('-').map(Number);
            if (y && m && d) setMoc(new Date(y, m - 1, d));
          }}
        />
        <span className="text-sm font-semibold text-ink">
          {cheDo === 'tuan' ? `${fmtDate(dau)} – ${fmtDate(addDays(dau, 6))}` : fmtDate(dau)}
        </span>
        <select
          className="field ml-auto h-9 w-auto py-1.5 text-sm"
          aria-label={t('lichPt.locHlv')}
          value={hlvId}
          onChange={(e) => setHlvChon(e.target.value)}
        >
          <option value="">{t('lichPt.moiHlv')}</option>
          {(dm.data?.hlv ?? []).map((h) => (
            <option key={h.id} value={h.id}>
              {h.hoTen}
            </option>
          ))}
        </select>
      </div>

      <QueryState isLoading={q.isLoading || dm.isLoading} isError={q.isError || dm.isError} error={q.error ?? dm.error} onRetry={() => void q.refetch()}>
        {cheDo === 'tuan' ? (
          <div className="grid grid-cols-1 gap-2 md:grid-cols-7">
            {ngays.map((d, i) => {
              const k = toIsoDate(d);
              const ds = buoi.filter((b) => toIsoDate(new Date(b.batDau)) === k);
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
                      {t(`lichPt.thu.${THU[i]}`)} {String(d.getDate()).padStart(2, '0')}/{String(d.getMonth() + 1).padStart(2, '0')}
                    </span>
                    <span className="text-xs tabular-nums text-muted">{ds.length || ''}</span>
                  </button>
                  {ds.map((b) => (
                    <TheBuoi key={b.id} b={b} hienHlv={!hlvId} onOpen={setActiveId} />
                  ))}
                </Card>
              );
            })}
          </div>
        ) : dsHlv.length === 0 ? (
          <Card className="p-6 text-center text-sm text-muted">{t('lichPt.khongCoHlv')}</Card>
        ) : (
          <LuoiNgay
            ngay={dau}
            hlv={dsHlv}
            buoi={buoi}
            ca={q.data?.ca ?? []}
            ban={q.data?.ban ?? []}
            coDat={coDat}
            onOpen={setActiveId}
            onDat={(hlv, luc) => setDat({ hlvId: hlv, batDau: luc })}
          />
        )}
      </QueryState>

      <BuoiDrawer b={active} danhMuc={dm.data} onClose={() => setActiveId(null)} />
      {moKhung ? (
        <KhungTrongDialog
          danhMuc={dm.data}
          locationId={locationId}
          hlvMacDinh={hlvId || undefined}
          tuNgayMacDinh={dau}
          datDuoc={coDat}
          onChon={(k) => {
            setMoKhung(false);
            setDat({ hlvId: k.hlvId, batDau: new Date(k.batDau) });
          }}
          onClose={() => setMoKhung(false)}
        />
      ) : null}
      {dat ? <DatLichDialog danhMuc={dm.data} locationId={locationId} macDinh={dat} onClose={() => setDat(null)} /> : null}
    </div>
  );
}

function TheBuoi({ b, hienHlv, onOpen }: { b: BuoiPt; hienHlv: boolean; onOpen: (id: string) => void }) {
  return (
    <button
      type="button"
      onClick={() => onOpen(b.id)}
      className={cn('flex flex-col gap-0.5 rounded-control border border-line border-l-4 bg-surface px-2 py-1.5 text-left hover:bg-brand-tint', mauBuoi(b))}
    >
      <span className="text-xs font-semibold tabular-nums text-ink">
        {gio(b.batDau)}–{gio(b.ketThuc)}
      </span>
      <span className="truncate text-sm font-medium text-ink">{b.khachTen}</span>
      <span className="flex items-center justify-between gap-1">
        <span className="truncate text-xs text-muted">{hienHlv ? b.hlvTen : b.maGoi}</span>
        <TrangThaiPill b={b} />
      </span>
    </button>
  );
}

/** Lưới một ngày: cột = HLV, hàng = giờ. */
function LuoiNgay({
  ngay,
  hlv,
  buoi,
  ca,
  ban,
  coDat,
  onOpen,
  onDat,
}: {
  ngay: Date;
  hlv: { id: string; hoTen: string }[];
  buoi: BuoiPt[];
  ca: Khoang[];
  ban: Khoang[];
  coDat: boolean;
  onOpen: (id: string) => void;
  onDat: (hlvId: string, luc: Date) => void;
}) {
  const t = useT();
  const goc = new Date(ngay.getFullYear(), ngay.getMonth(), ngay.getDate(), GIO_DAU).getTime();
  const cao = (GIO_CUOI - GIO_DAU) * PX_GIO;
  const viTri = (iso: string) => Math.max(0, Math.min(cao, ((Date.parse(iso) - goc) / 3_600_000) * PX_GIO));
  const gios = Array.from({ length: GIO_CUOI - GIO_DAU }, (_, i) => GIO_DAU + i);

  return (
    <Card className="overflow-x-auto p-0">
      <div className="flex min-w-max">
        <div className="sticky left-0 z-10 w-14 shrink-0 border-r border-line bg-surface">
          <div className="h-10 border-b border-line" />
          <div className="relative" style={{ height: cao }}>
            {gios.map((h) => (
              <div key={h} className="absolute right-1 -translate-y-1/2 text-xs tabular-nums text-muted" style={{ top: (h - GIO_DAU) * PX_GIO }}>
                {String(h).padStart(2, '0')}:00
              </div>
            ))}
          </div>
        </div>
        {hlv.map((h) => {
          const caH = ca.filter((k) => k.hlvId === h.id);
          const banH = ban.filter((k) => k.hlvId === h.id);
          const buoiH = buoi.filter((b) => b.hlvId === h.id);
          return (
            <div key={h.id} className="w-48 shrink-0 border-r border-line">
              <div className="flex h-10 flex-col justify-center border-b border-line px-2">
                <span className="truncate text-sm font-semibold text-ink">{h.hoTen}</span>
                <span className="text-xs text-muted">
                  {caH.length > 0 ? caH.map((k) => `${gio(k.batDau)}–${gio(k.ketThuc)}`).join(', ') : t('lichPt.chuaXepCa')}
                </span>
              </div>
              <div
                className={cn('relative', coDat && 'cursor-pointer')}
                style={{ height: cao }}
                onClick={(e) => {
                  if (!coDat || e.target !== e.currentTarget) return;
                  const y = e.nativeEvent.offsetY;
                  const phut = Math.floor((y / PX_GIO) * 2) * 30;
                  const luc = new Date(goc + phut * 60_000);
                  if (luc.getTime() < Date.now() - 5 * 60_000) return;
                  onDat(h.id, luc);
                }}
              >
                {gios.map((g) => (
                  <div key={g} className="pointer-events-none absolute inset-x-0 border-t border-line/60" style={{ top: (g - GIO_DAU) * PX_GIO }} />
                ))}
                {caH.map((k, i) => (
                  <div
                    key={`ca${i}`}
                    className="pointer-events-none absolute inset-x-0 bg-pill-ok-bg/50"
                    style={{ top: viTri(k.batDau), height: viTri(k.ketThuc) - viTri(k.batDau) }}
                  />
                ))}
                {banH.map((k, i) => (
                  <div
                    key={`ban${i}`}
                    title={k.ghiChu ?? t(`lichPt.ban.${k.loai}`)}
                    className="pointer-events-none absolute inset-x-1 rounded bg-pill-muted-bg px-1 text-[11px] text-pill-muted-fg"
                    style={{ top: viTri(k.batDau), height: Math.max(14, viTri(k.ketThuc) - viTri(k.batDau)) }}
                  >
                    {t(`lichPt.ban.${k.loai}`)}
                  </div>
                ))}
                {buoiH.map((b) => (
                  <button
                    key={b.id}
                    type="button"
                    onClick={() => onOpen(b.id)}
                    className={cn(
                      'absolute inset-x-1 overflow-hidden rounded-control border border-line border-l-4 bg-surface px-1.5 py-0.5 text-left shadow-sm hover:bg-brand-tint',
                      mauBuoi(b),
                    )}
                    style={{ top: viTri(b.batDau), height: Math.max(22, viTri(b.ketThuc) - viTri(b.batDau)) }}
                  >
                    <span className="block truncate text-xs font-semibold text-ink">
                      {gio(b.batDau)} {b.khachTen}
                    </span>
                    <span className="block truncate text-[11px] text-muted">{t(`lichPt.trangThai.${b.trangThai}`)}</span>
                  </button>
                ))}
              </div>
            </div>
          );
        })}
      </div>
    </Card>
  );
}
