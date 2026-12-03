'use client';

import { useMemo, useRef, useState, useSyncExternalStore, type KeyboardEvent } from 'react';
import Link from 'next/link';
import { CalendarClock, ChevronLeft, ChevronRight, Plus, Search } from 'lucide-react';
import { useSession } from '@/components/auth/SessionProvider';
import { hasMinRole } from '@/lib/auth/permissions';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { Button, Card, ChonMot, NgayInput, NhomChon, QueryState } from '@/components/ui';
import { addDays, fmtDate, mondayOf, toIsoDate } from '@/lib/format';
import { cn } from '@/lib/utils';
import { BuoiDrawer, CauHinhNut, DatLichDialog, LichPtDau, TrangThaiPill, gio, mauBuoi, type DatLichMacDinh } from './chung';
import { useDanhMucPt, useLichPt } from './hooks';
import { CoachCardDialog } from './CoachCardDialog';
import { KhungTrongDialog } from './KhungTrongDialog';
import type { BuoiPt, Khoang, OpeningHours } from './types';

/* (32, 33) Lịch HLV — tuần hoặc ngày.

   Tuần: 7 cột ngày, mỗi buổi một thẻ. Ngày: lưới giờ 06:00–22:00, mỗi HLV một cột — nền xanh
   nhạt là ca làm (employee_shifts), nền xám là việc bận khác (tư vấn, nghỉ, lớp). Mỗi khung 30 phút
   trống trong cột HLV là một ô đặt lịch nhanh (chỉ người có quyền đặt): chuột nhấp đúp (nhấp một lần
   chỉ chọn ô), cảm ứng chạm một lần, bàn phím Tab vào lưới → phím mũi tên → Enter. */

type CheDo = 'tuan' | 'ngay';
const GIO_DAU = 6;
const GIO_CUOI = 22;
const PX_GIO = 56;
/* Cảm ứng: khung 30 phút cao 44px cho dễ chạm. */
const PX_GIO_CAM_UNG = 88;
const PHUT_O = 30;
const SO_O = ((GIO_CUOI - GIO_DAU) * 60) / PHUT_O;
const THU = ['t2', 't3', 't4', 't5', 't6', 't7', 'cn'] as const;

const CAM_UNG = '(pointer: coarse)';
function theoDoiCamUng(bao: () => void) {
  const mq = window.matchMedia(CAM_UNG);
  mq.addEventListener('change', bao);
  return () => mq.removeEventListener('change', bao);
}
/** Màn chạm (điện thoại, tablet): không có rê chuột nên ô trống phải luôn hiện. */
function useCamUng(): boolean {
  return useSyncExternalStore(theoDoiCamUng, () => window.matchMedia(CAM_UNG).matches, () => false);
}

export function LichHlvScreen() {
  const t = useT();
  const actor = useSession();
  const { current: scope } = useLocationScope();
  const locationId = scope === ALL_LOCATIONS ? undefined : scope;
  const dm = useDanhMucPt(locationId);

  const [cheDo, setCheDo] = useState<CheDo>('ngay');
  const [moc, setMoc] = useState(() => new Date());
  const [hlvChon, setHlvChon] = useState<string | null>(null);
  /* S-26: coach whose card is open. */
  const [theHlv, setTheHlv] = useState<string | null>(null);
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
  /* S-13B: opening hours of the chosen club by day (all clubs at once have no single hours). */
  const gioMoCua = (d: string) =>
    locationId ? q.data?.openingHours?.find((g) => g.locationId === locationId && g.date === d) : undefined;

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
        <NhomChon
          aria-label={t('lichPt.cheDo.nhan')}
          value={cheDo}
          onChange={setCheDo}
          options={(['ngay', 'tuan'] as const).map((c) => ({ value: c, label: t(`lichPt.cheDo.${c}`) }))}
        />
        <Button size="sm" variant="ghost" aria-label={t('lichPt.truoc')} onClick={() => setMoc((d) => addDays(d, -soNgay))}>
          <ChevronLeft className="h-4 w-4" aria-hidden />
        </Button>
        <Button size="sm" variant="ghost" onClick={() => setMoc(new Date())}>
          {t('lichPt.homNay')}
        </Button>
        <Button size="sm" variant="ghost" aria-label={t('lichPt.sau')} onClick={() => setMoc((d) => addDays(d, soNgay))}>
          <ChevronRight className="h-4 w-4" aria-hidden />
        </Button>
        <NgayInput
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
        {/* Danh sách người → ô chọn có tìm (CHUAN_UI §3); bỏ chọn = mọi HLV. */}
        <ChonMot
          aria-label={t('lichPt.locHlv')}
          className="ml-auto w-56"
          placeholder={t('lichPt.moiHlv')}
          coTheXoa
          giaTri={hlvId}
          onChange={(v) => setHlvChon(v ?? '')}
          muc={(dm.data?.hlv ?? []).map((h) => ({ giaTri: h.id, nhan: h.hoTen }))}
        />
      </div>

      <QueryState isLoading={q.isLoading || dm.isLoading} isError={q.isError || dm.isError} error={q.error ?? dm.error} onRetry={() => void q.refetch()}>
        {cheDo === 'tuan' ? (
          <div className="grid grid-cols-1 gap-2 md:grid-cols-7">
            {ngays.map((d, i) => {
              const k = toIsoDate(d);
              const ds = buoi.filter((b) => toIsoDate(new Date(b.batDau)) === k);
              const mo = gioMoCua(k);
              return (
                <Card
                  key={k}
                  className={cn('flex min-h-40 flex-col gap-2 p-2', k === homNay && 'ring-1 ring-brand', mo?.closed && 'bg-bg')}
                >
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
                  {mo ? (
                    <span className="text-xs text-muted">
                      {mo.closed ? t('lichPt.lich.clbNghi') : `${gio(mo.opensAt ?? '')}–${gio(mo.closesAt ?? '')}`}
                    </span>
                  ) : null}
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
          <>
            {coDat ? <p className="text-xs text-muted">{t('lichPt.lich.goiYDat')}</p> : null}
            <LuoiNgay
              ngay={dau}
              hlv={dsHlv}
              buoi={buoi}
              ca={q.data?.ca ?? []}
              ban={q.data?.ban ?? []}
              gioMo={gioMoCua(toIsoDate(dau))}
              coDat={coDat}
              bayGio={q.dataUpdatedAt}
              onOpen={setActiveId}
              onDat={(hlv, luc) => setDat({ hlvId: hlv, batDau: luc })}
              onXemHlv={setTheHlv}
            />
          </>
        )}
      </QueryState>

      <BuoiDrawer b={active} danhMuc={dm.data} onClose={() => setActiveId(null)} />
      <CoachCardDialog coachId={theHlv} onClose={() => setTheHlv(null)} />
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
  gioMo,
  coDat,
  bayGio,
  onOpen,
  onDat,
  onXemHlv,
}: {
  ngay: Date;
  hlv: { id: string; hoTen: string }[];
  buoi: BuoiPt[];
  ca: Khoang[];
  ban: Khoang[];
  /** Club opening hours of the day (S-13B): outside them is greyed and not bookable. */
  gioMo?: OpeningHours;
  coDat: boolean;
  /** Mốc "bây giờ" để bỏ khung đã qua — lấy theo lần tải lịch (tự làm mới 30 giây). */
  bayGio: number;
  onOpen: (id: string) => void;
  onDat: (hlvId: string, luc: Date) => void;
  /** Opens the coach card (S-26). */
  onXemHlv: (hlvId: string) => void;
}) {
  const t = useT();
  const camUng = useCamUng();
  const pxGio = camUng ? PX_GIO_CAM_UNG : PX_GIO;
  const goc = new Date(ngay.getFullYear(), ngay.getMonth(), ngay.getDate(), GIO_DAU).getTime();
  const cao = (GIO_CUOI - GIO_DAU) * pxGio;
  const viTri = (iso: string) => Math.max(0, Math.min(cao, ((Date.parse(iso) - goc) / 3_600_000) * pxGio));
  const gios = Array.from({ length: GIO_CUOI - GIO_DAU }, (_, i) => GIO_DAU + i);
  const khung = useRef<HTMLDivElement>(null);
  /* Loại con trỏ của lần bấm gần nhất: chạm / bút mở form ngay (cảm ứng không có nhấp đúp). */
  const conTro = useRef('mouse');
  const [chon, setChon] = useState<{ hlv: string; o: number } | null>(null);

  /* Outside opening hours: [from, to) ms ranges of the grid. */
  const ngoaiGio = useMemo(() => {
    const cuoiLuoi = goc + (GIO_CUOI - GIO_DAU) * 3_600_000;
    if (!gioMo) return [] as [number, number][];
    if (gioMo.closed || !gioMo.opensAt || !gioMo.closesAt) return [[goc, cuoiLuoi]] as [number, number][];
    const mo = Date.parse(gioMo.opensAt);
    const dong = Date.parse(gioMo.closesAt);
    return ([[goc, mo], [dong, cuoiLuoi]] as [number, number][]).filter(([a, b]) => b > a);
  }, [gioMo, goc]);

  /* Ô trống của từng HLV: chưa qua giờ, trong giờ mở cửa và không trùng buổi đã đặt của HLV đó. */
  const oTrong = useMemo(() => {
    const m = new Map<string, number[]>();
    if (!coDat) return m;
    const nguong = bayGio - 5 * 60_000;
    for (const h of hlv) {
      const ds = buoi.filter((b) => b.hlvId === h.id).map((b) => [Date.parse(b.batDau), Date.parse(b.ketThuc)] as const);
      const os: number[] = [];
      for (let o = 0; o < SO_O; o++) {
        const tu = goc + o * PHUT_O * 60_000;
        const den = tu + PHUT_O * 60_000;
        if (tu >= nguong && !ds.some(([a, b]) => a < den && b > tu) && !ngoaiGio.some(([a, b]) => a < den && b > tu)) {
          os.push(o);
        }
      }
      m.set(h.id, os);
    }
    return m;
  }, [coDat, hlv, buoi, goc, bayGio, ngoaiGio]);
  const lucO = (o: number) => new Date(goc + o * PHUT_O * 60_000);
  /* Một điểm dừng Tab cho cả lưới: ô đang chọn, không thì ô trống đầu tiên. */
  const dau = hlv.map((h) => ({ hlv: h.id, o: oTrong.get(h.id)?.[0] })).find((x) => x.o !== undefined);
  const dung = chon && oTrong.get(chon.hlv)?.includes(chon.o) ? chon : dau ? { hlv: dau.hlv, o: dau.o as number } : null;

  const toi = (hlvId: string, o: number) => {
    setChon({ hlv: hlvId, o });
    khung.current?.querySelector<HTMLButtonElement>(`[data-o="${hlvId}:${o}"]`)?.focus();
  };
  const phim = (e: KeyboardEvent<HTMLButtonElement>, hlvId: string, o: number) => {
    const ds = oTrong.get(hlvId) ?? [];
    const cot = hlv.findIndex((h) => h.id === hlvId);
    const ganNhat = (id: string) => {
      const x = oTrong.get(id) ?? [];
      return x.length ? x.reduce((a, b) => (Math.abs(b - o) < Math.abs(a - o) ? b : a)) : undefined;
    };
    let dich: { hlv: string; o: number } | undefined;
    if (e.key === 'ArrowDown') {
      const sau = ds.find((x) => x > o);
      dich = sau !== undefined ? { hlv: hlvId, o: sau } : undefined;
    } else if (e.key === 'ArrowUp') {
      const truoc = ds.filter((x) => x < o).pop();
      dich = truoc !== undefined ? { hlv: hlvId, o: truoc } : undefined;
    } else if (e.key === 'ArrowLeft' || e.key === 'ArrowRight') {
      const buoc = e.key === 'ArrowLeft' ? -1 : 1;
      for (let i = cot + buoc; i >= 0 && i < hlv.length; i += buoc) {
        const id = hlv[i]?.id ?? '';
        const g = ganNhat(id);
        if (g !== undefined) {
          dich = { hlv: id, o: g };
          break;
        }
      }
    } else return;
    e.preventDefault();
    if (dich) toi(dich.hlv, dich.o);
  };

  return (
    <Card className="overflow-x-auto p-0">
      <div ref={khung} className="flex min-w-max">
        <div className="sticky left-0 z-10 w-14 shrink-0 border-r border-line bg-surface">
          <div className="h-10 border-b border-line" />
          <div className="relative" style={{ height: cao }}>
            {gios.map((h) => (
              <div key={h} className="absolute right-1 -translate-y-1/2 text-xs tabular-nums text-muted" style={{ top: (h - GIO_DAU) * pxGio }}>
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
            <div key={h.id} className="w-48 shrink-0 border-r border-line max-md:min-w-48 max-md:flex-1">
              <div className="flex h-10 flex-col justify-center border-b border-line px-2">
                <Button
                  variant="link"
                  className="justify-start truncate text-sm font-semibold"
                  aria-label={t('lichPt.the.xem', { ten: h.hoTen })}
                  onClick={() => onXemHlv(h.id)}
                >
                  {h.hoTen}
                </Button>
                <span className="text-xs text-muted">
                  {caH.length > 0 ? caH.map((k) => `${gio(k.batDau)}–${gio(k.ketThuc)}`).join(', ') : t('lichPt.chuaXepCa')}
                </span>
              </div>
              <div className="relative" style={{ height: cao }}>
                {gios.map((g) => (
                  <div key={g} className="pointer-events-none absolute inset-x-0 border-t border-line/60" style={{ top: (g - GIO_DAU) * pxGio }} />
                ))}
                {ngoaiGio.map(([a, b], i) => (
                  <div
                    key={`ngoai${i}`}
                    aria-hidden
                    className="pointer-events-none absolute inset-x-0 bg-bg"
                    style={{ top: viTri(new Date(a).toISOString()), height: viTri(new Date(b).toISOString()) - viTri(new Date(a).toISOString()) }}
                  />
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
                    className="pointer-events-none absolute inset-x-1 rounded bg-pill-muted-bg px-1 text-2xs text-pill-muted-fg"
                    style={{ top: viTri(k.batDau), height: Math.max(14, viTri(k.ketThuc) - viTri(k.batDau)) }}
                  >
                    {t(`lichPt.ban.${k.loai}`)}
                  </div>
                ))}
                {(oTrong.get(h.id) ?? []).map((o) => {
                  const luc = lucO(o);
                  const dangChon = chon?.hlv === h.id && chon.o === o;
                  return (
                    <button
                      key={`o${o}`}
                      type="button"
                      data-o={`${h.id}:${o}`}
                      tabIndex={dung?.hlv === h.id && dung.o === o ? 0 : -1}
                      aria-label={t('lichPt.lich.oTrong', { hlv: h.hoTen, gio: gio(luc.toISOString()) })}
                      aria-pressed={dangChon}
                      onPointerDown={(e) => {
                        conTro.current = e.pointerType;
                      }}
                      onClick={(e) => {
                        /* detail 0 = Enter / Space; chạm thì mở ngay; chuột một lần chỉ chọn ô. */
                        setChon({ hlv: h.id, o });
                        if (e.detail === 0 || conTro.current !== 'mouse') onDat(h.id, luc);
                      }}
                      onDoubleClick={() => onDat(h.id, luc)}
                      onFocus={() => setChon({ hlv: h.id, o })}
                      onKeyDown={(e) => phim(e, h.id, o)}
                      className="group absolute inset-x-0 cursor-pointer p-0.5 text-left focus:outline-none"
                      style={{ top: (o * PHUT_O * pxGio) / 60, height: (PHUT_O * pxGio) / 60 }}
                    >
                      {/* Cảm ứng: khung luôn hiện (không dùng hover — iOS sẽ nuốt lần chạm đầu).
                          Chuột: hiện khi rê vào; ô đang chọn viền đậm + gợi ý nhấp đúp. */}
                      <span
                        className={cn(
                          'flex h-full items-center gap-1.5 truncate rounded border px-1.5 text-xs font-medium text-brand-ink',
                          'group-focus-visible:ring-2 group-focus-visible:ring-brand group-active:bg-brand-soft',
                          dangChon
                            ? 'border-brand bg-brand-tint'
                            : camUng
                              ? 'border-dashed border-brand/40'
                              : 'border-transparent opacity-0 group-hover:border-dashed group-hover:border-brand/50 group-hover:bg-brand-tint/60 group-hover:opacity-100',
                        )}
                      >
                        + {gio(luc.toISOString())}
                        {dangChon && !camUng ? <span className="truncate font-normal text-muted">{t('lichPt.lich.nhapDup')}</span> : null}
                      </span>
                    </button>
                  );
                })}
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
                    <span className="block truncate text-2xs text-muted">{t(`lichPt.trangThai.${b.trangThai}`)}</span>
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
