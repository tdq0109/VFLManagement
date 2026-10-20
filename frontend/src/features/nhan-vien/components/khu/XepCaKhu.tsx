'use client';

import { useMemo, useState } from 'react';
import { AlertTriangle, Ban, CalendarClock, ChevronLeft, ChevronRight, Copy, Layers, X } from 'lucide-react';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { Button, Card, ConfirmDialog, QueryState, toast } from '@/components/ui';
import { addDays, fmtDate, mondayOf, toIsoDate } from '@/lib/format';
import { cn } from '@/lib/utils';
import { loiXepCa, useBangCa, useChepTuan, useTaoCa, useTaoChan } from '../../hooks/useXepCa';
import {
  LOAI_CHAN,
  NHOM_VI_TRI,
  type BangCa,
  type CaLam,
  type ChanGio,
  type CheDoXepCa,
  type GioMoCua,
  type KetQuaCa,
  type LoaiChan,
  type NghiCa,
} from '../../xepCa';
import {
  ChanDialog,
  GioMoCuaDialog,
  MauCaDialog,
  SuaCaDialog,
  gioCua,
  ngayCua,
  ngoaiGio,
  thuCua,
  trungNghi,
} from '../xep-ca/hopThoai';

/* Khu Xếp ca (SRS STF-03) + giờ hoạt động CLB (SYS-02).

   Lưới nhân viên × 7 ngày của một CLB. Bấm ô trống để chọn (nhiều ô, nhiều người), rồi xếp một
   lần theo mẫu ca hoặc giờ tay, hoặc chặn giờ (lịch chặn: nhân viên bận, Lịch PT không đặt vào).
   Ô không xếp được (trùng ca khác, ngày OFF / phép đã duyệt, trùng buổi PT…) được bỏ qua và liệt
   kê lý do. Bấm một ca / lịch chặn để xem, sửa, huỷ. "Chép tuần trước" nhân bản cả tuần.

   Hai chế độ:
   - 'quan-ly' (Nhân sự → Xếp ca): người xếp ca thao tác cho nhân viên của CLB.
   - 'ca-nhan' (Lịch PT → Lịch làm của tôi, STF-03 tác nhân PT): chỉ một hàng là chính mình;
     tự khai ca / chặn giờ cho ngày chưa qua; ca do quản lý xếp chỉ xem.

   Lịch PT đọc chính dữ liệu này: HLV có ca trong ngày thì buổi PT phải nằm trong ca, CLB đã khai
   giờ thì buổi phải nằm trong giờ mở cửa, lịch chặn là giờ bận. Ca có buổi PT không huỷ / thu hẹp được. */

const KHAC = 'KHAC';

export function XepCaKhu({ cheDo = 'quan-ly' }: { cheDo?: CheDoXepCa }) {
  const t = useT();
  const caNhan = cheDo === 'ca-nhan';
  const { current } = useLocationScope();
  /* Chế độ cá nhân không theo bộ chọn CLB trên đầu trang: chỉ các CLB mình làm. */
  const clbPhamVi = caNhan || current === ALL_LOCATIONS ? undefined : current;
  const [clbChon, setClbChon] = useState<string | undefined>(undefined);
  const [moc, setMoc] = useState(() => mondayOf(new Date()));
  const tuNgay = toIsoDate(moc);
  const denNgay = toIsoDate(addDays(moc, 6));
  const q = useBangCa({ cheDo, locationId: clbPhamVi ?? clbChon, tuNgay, denNgay });
  const data = q.data;
  const [viTri, setViTri] = useState('');
  const [chon, setChon] = useState<Set<string>>(() => new Set());
  const [khoaChon, setKhoaChon] = useState('');
  const khoa = `${data?.clb.id ?? ''}|${tuNgay}`;
  if (khoa !== khoaChon) {
    setKhoaChon(khoa);
    setChon(new Set());
  }
  const [suaCa, setSuaCa] = useState<CaLam | null>(null);
  const [xemChan, setXemChan] = useState<ChanGio | null>(null);
  const [moGio, setMoGio] = useState(false);
  const [moMau, setMoMau] = useState(false);
  const [hoiChep, setHoiChep] = useState(false);
  const [ketQua, setKetQua] = useState<KetQuaCa | null>(null);
  const chep = useChepTuan();

  const homNay = toIsoDate(new Date());
  const ngays = useMemo(() => Array.from({ length: 7 }, (_, i) => addDays(moc, i)), [moc]);
  const nhanVien = useMemo(() => {
    const ds = data?.nhanVien ?? [];
    if (!viTri) return ds;
    if (viTri === KHAC) return ds.filter((n) => !n.viTri.some((v) => (NHOM_VI_TRI as readonly string[]).includes(v)));
    return ds.filter((n) => n.viTri.includes(viTri));
  }, [data, viTri]);
  const tenNv = useMemo(() => new Map((data?.nhanVien ?? []).map((n) => [n.id, n.hoTen])), [data]);
  const xepDuoc = Boolean(caNhan ? data?.quyen.tuKhai : data?.quyen.xepCa);
  /* Chế độ cá nhân chỉ khai cho ngày chưa qua. */
  const chonDuoc = (ngay: string) => xepDuoc && (!caNhan || ngay >= homNay);

  const doiO = (nvId: string, ngay: string) =>
    setChon((s) => {
      const n = new Set(s);
      const k = `${nvId}|${ngay}`;
      if (n.has(k)) n.delete(k);
      else n.add(k);
      return n;
    });
  const chonCaTuan = (nvId: string) =>
    setChon((s) => {
      const n = new Set(s);
      // Bỏ ngày đã qua, ngày CLB nghỉ, ngày đã có ca và ngày nghỉ đã duyệt — chọn nhanh chỉ lấy ô trống xếp được.
      const ks = ngays
        .filter((d) => {
          const ngay = toIsoDate(d);
          if (ngay < homNay || !data) return false;
          if (data.gioMoCua.find((g) => g.thu === thuCua(d))?.nghi) return false;
          if (data.ca.some((c) => c.nhanVienId === nvId && ngayCua(c.batDau) === ngay)) return false;
          return !data.nghi.some((n) => n.nhanVienId === nvId && n.trangThai === 'approved' && trongNgay(n, d));
        })
        .map((d) => `${nvId}|${toIsoDate(d)}`);
      if (ks.length === 0) return s;
      const daChonHet = ks.every((k) => n.has(k));
      ks.forEach((k) => (daChonHet ? n.delete(k) : n.add(k)));
      return n;
    });

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex flex-wrap items-center gap-2">
          <Button size="sm" variant="ghost" aria-label={t('xepCa.tuanTruoc')} onClick={() => setMoc((d) => addDays(d, -7))}>
            <ChevronLeft className="h-4 w-4" aria-hidden />
          </Button>
          <Button size="sm" variant="ghost" onClick={() => setMoc(mondayOf(new Date()))}>
            {t('xepCa.tuanNay')}
          </Button>
          <Button size="sm" variant="ghost" aria-label={t('xepCa.tuanSau')} onClick={() => setMoc((d) => addDays(d, 7))}>
            <ChevronRight className="h-4 w-4" aria-hidden />
          </Button>
          <span className="text-sm font-semibold tabular-nums text-ink">
            {fmtDate(moc)} – {fmtDate(addDays(moc, 6))}
          </span>
          {!clbPhamVi && data && data.dsClb.length > 1 ? (
            <select
              className="field h-9 w-auto py-1.5 text-sm"
              aria-label={t('xepCa.clb')}
              value={data.clb.id}
              onChange={(e) => setClbChon(e.target.value)}
            >
              {data.dsClb.map((c) => (
                <option key={c.id} value={c.id}>
                  {c.ten}
                </option>
              ))}
            </select>
          ) : data && caNhan ? (
            <span className="text-sm text-muted">{data.clb.ten}</span>
          ) : null}
          {!caNhan ? (
            <select className="field h-9 w-auto py-1.5 text-sm" aria-label={t('xepCa.locViTri')} value={viTri} onChange={(e) => setViTri(e.target.value)}>
              <option value="">{t('xepCa.moiViTri')}</option>
              {NHOM_VI_TRI.map((v) => (
                <option key={v} value={v}>
                  {t(`xepCa.viTri.${v}`)}
                </option>
              ))}
              <option value={KHAC}>{t('xepCa.viTri.KHAC')}</option>
            </select>
          ) : null}
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <Button size="sm" variant="ghost" onClick={() => setMoGio(true)} disabled={!data}>
            <CalendarClock className="h-4 w-4" aria-hidden />
            {t('xepCa.gioMoCua')}
          </Button>
          {!caNhan ? (
            <Button size="sm" variant="ghost" onClick={() => setMoMau(true)} disabled={!data}>
              <Layers className="h-4 w-4" aria-hidden />
              {t('xepCa.mauCa')}
            </Button>
          ) : null}
          {xepDuoc && !caNhan ? (
            <Button size="sm" variant="subtle" onClick={() => setHoiChep(true)} disabled={!data}>
              <Copy className="h-4 w-4" aria-hidden />
              {t('xepCa.chepTuanTruoc')}
            </Button>
          ) : null}
        </div>
      </div>

      {caNhan ? <p className="text-sm text-muted">{t('xepCa.caNhan.moTa')}</p> : null}
      {data && !caNhan ? <TomTatGio gio={data.gioMoCua} /> : null}
      {ketQua ? <KetQuaPanel kq={ketQua} tenNv={tenNv} onDong={() => setKetQua(null)} /> : null}

      <Card className="p-0">
        <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
          {data ? (
            <div className="overflow-x-auto">
              <table className="w-full min-w-[960px] border-collapse text-sm">
                <thead>
                  <tr className="border-b border-line bg-bg">
                    <th className="sticky left-0 z-10 w-52 bg-bg px-3 py-2 text-left font-semibold text-ink">{t('xepCa.nhanVien')}</th>
                    {ngays.map((d) => {
                      const g = data.gioMoCua.find((x) => x.thu === thuCua(d));
                      const laHomNay = toIsoDate(d) === homNay;
                      return (
                        <th key={d.toISOString()} className={cn('px-2 py-2 text-left font-semibold', laHomNay ? 'text-brand-ink' : 'text-ink')}>
                          <div>
                            {t(`xepCa.thu.${thuCua(d)}`)} {String(d.getDate()).padStart(2, '0')}/{String(d.getMonth() + 1).padStart(2, '0')}
                          </div>
                          <div className="text-[11px] font-normal text-muted">
                            {!g ? '—' : g.nghi ? t('xepCa.clbNghi') : `${g.mo}–${g.dong}${g.quaDem ? ' (+1)' : ''}`}
                          </div>
                        </th>
                      );
                    })}
                  </tr>
                </thead>
                <tbody>
                  {nhanVien.length === 0 ? (
                    <tr>
                      <td colSpan={8} className="px-3 py-6 text-center text-muted">
                        {t('xepCa.khongCoNhanVien')}
                      </td>
                    </tr>
                  ) : null}
                  {nhanVien.map((nv) => (
                    <tr key={nv.id} className="border-b border-line align-top">
                      <th scope="row" className="sticky left-0 z-10 bg-surface px-3 py-2 text-left font-normal">
                        <div className="font-medium text-ink">{nv.hoTen}</div>
                        <div className="mt-0.5 flex flex-wrap items-center gap-1 text-[11px] text-muted">
                          {nv.maNhanVien ? <span className="tabular-nums">{nv.maNhanVien}</span> : null}
                          {nv.viTri.map((v) => (
                            <span key={v} className="rounded bg-pill-bg px-1 text-pill-fg">
                              {t(`xepCa.viTri.${v}`)}
                            </span>
                          ))}
                          {nv.trangThai === 'on_leave' ? <span className="rounded bg-pill-warn-bg px-1 text-pill-warn-fg">{t('xepCa.dangNghiDai')}</span> : null}
                        </div>
                        {xepDuoc ? (
                          <button type="button" className="mt-1 text-[11px] text-brand hover:underline" onClick={() => chonCaTuan(nv.id)}>
                            {t('xepCa.chonCaTuan')}
                          </button>
                        ) : null}
                      </th>
                      {ngays.map((d) => {
                        const ngay = toIsoDate(d);
                        const k = `${nv.id}|${ngay}`;
                        const ca = data.ca.filter((c) => c.nhanVienId === nv.id && ngayCua(c.batDau) === ngay);
                        const nghi = data.nghi.filter((n) => n.nhanVienId === nv.id && trongNgay(n, d));
                        const chan = data.chan.filter((c) => c.nhanVienId === nv.id && ngayCua(c.batDau) === ngay);
                        const daChon = chon.has(k);
                        const duoc = chonDuoc(ngay);
                        return (
                          <td
                            key={ngay}
                            className={cn(
                              'h-16 min-w-32 border-l border-line px-1.5 py-1.5',
                              duoc && 'cursor-pointer hover:bg-brand-tint',
                              !duoc && caNhan && 'bg-bg',
                              daChon && 'bg-brand-tint ring-2 ring-inset ring-brand',
                            )}
                            onClick={duoc ? () => doiO(nv.id, ngay) : undefined}
                            aria-selected={daChon}
                          >
                            <div className="space-y-1">
                              {nghi.map((n, i) => (
                                <div
                                  key={i}
                                  className={cn(
                                    'rounded px-1.5 py-0.5 text-[11px]',
                                    n.trangThai === 'approved' ? 'bg-pill-bad-bg text-pill-bad-fg' : 'border border-dashed border-warn text-warn',
                                  )}
                                >
                                  {t(`xepCa.nghi.${n.loai}`)}
                                  {n.trangThai === 'requested' ? ` · ${t('xepCa.choDuyet')}` : ''}
                                </div>
                              ))}
                              {ca.map((c) => (
                                <ChipCa key={c.id} c={c} data={data} onMo={() => setSuaCa(c)} />
                              ))}
                              {chan.map((c) => (
                                <ChipChan key={c.id} c={c} onMo={() => setXemChan(c)} />
                              ))}
                            </div>
                          </td>
                        );
                      })}
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          ) : null}
        </QueryState>
      </Card>

      <ChuThich caNhan={caNhan} />

      {data && chon.size > 0 ? (
        <ThanhXep
          data={data}
          chon={chon}
          onBoChon={() => setChon(new Set())}
          onXong={(kq) => {
            setChon(new Set());
            setKetQua(kq.boQua.length > 0 ? kq : null);
          }}
        />
      ) : null}

      {suaCa && data ? (
        <SuaCaDialog ca={suaCa} data={data} tenNhanVien={tenNv.get(suaCa.nhanVienId) ?? ''} onClose={() => setSuaCa(null)} />
      ) : null}
      {xemChan && data ? (
        <ChanDialog chan={xemChan} data={data} tenNhanVien={tenNv.get(xemChan.nhanVienId) ?? ''} onClose={() => setXemChan(null)} />
      ) : null}
      {moGio && data ? <GioMoCuaDialog clb={data.clb} gio={data.gioMoCua} suaDuoc={data.quyen.cauHinh} onClose={() => setMoGio(false)} /> : null}
      {moMau && data ? <MauCaDialog data={data} onClose={() => setMoMau(false)} /> : null}
      {data && !caNhan ? (
        <ConfirmDialog
          open={hoiChep}
          onOpenChange={setHoiChep}
          title={t('xepCa.chepTuanTruoc')}
          description={t('xepCa.chepMoTa', { tu: fmtDate(addDays(moc, -7)), den: fmtDate(moc) })}
          pending={chep.isPending}
          onConfirm={() =>
            chep.mutate(
              { locationId: data.clb.id, tuTuan: toIsoDate(addDays(moc, -7)), denTuan: tuNgay },
              {
                onSuccess: (kq) => {
                  setHoiChep(false);
                  toast.ok(t('xepCa.tb.daChep', { so: kq.daTao, bo: kq.boQua.length }));
                  setKetQua(kq.boQua.length > 0 ? kq : null);
                },
                onError: (e) => {
                  setHoiChep(false);
                  toast.error(loiXepCa(e, t) ?? '');
                },
              },
            )
          }
        />
      ) : null}
    </div>
  );
}

function trongNgay(n: NghiCa, d: Date): boolean {
  const dau = d.getTime();
  const cuoi = addDays(d, 1).getTime();
  return new Date(n.batDau).getTime() < cuoi && new Date(n.ketThuc).getTime() > dau;
}

function ChipCa({ c, data, onMo }: { c: CaLam; data: BangCa; onMo: () => void }) {
  const t = useT();
  const khacClb = c.locationId !== data.clb.id;
  const ngoai = !khacClb && ngoaiGio(c, data.gioMoCua);
  const nghi = trungNghi(c, data);
  return (
    <button
      type="button"
      onClick={(e) => {
        e.stopPropagation();
        onMo();
      }}
      className={cn(
        'block w-full rounded px-1.5 py-1 text-left text-[11px] leading-tight',
        khacClb ? 'bg-pill-muted-bg text-pill-muted-fg' : 'bg-pill-ok-bg text-pill-ok-fg hover:ring-1 hover:ring-ok',
        nghi && 'ring-1 ring-bad',
      )}
      title={khacClb ? t('xepCa.caClbKhac', { clb: c.locationTen }) : nghi ? t('xepCa.trungNghi') : undefined}
    >
      <span className="font-semibold tabular-nums">
        {gioCua(c.batDau)}–{gioCua(c.ketThuc)}
      </span>
      {ngoai ? <AlertTriangle className="ml-1 inline h-3 w-3 text-warn" aria-label={t('xepCa.ngoaiGio')} /> : null}
      {nghi ? <AlertTriangle className="ml-1 inline h-3 w-3 text-bad" aria-label={t('xepCa.trungNghi')} /> : null}
      <span className="block truncate">{khacClb ? c.locationTen : (c.mauTen ?? t('xepCa.gioTay'))}</span>
      {c.soBuoiPt > 0 ? <span className="block text-[10px] font-semibold">{t('xepCa.soBuoiPt', { so: c.soBuoiPt })}</span> : null}
      {c.tuKhai && data.cheDo === 'quan-ly' ? <span className="block text-[10px] italic">{t('xepCa.tuKhai')}</span> : null}
    </button>
  );
}

function ChipChan({ c, onMo }: { c: ChanGio; onMo: () => void }) {
  const t = useT();
  return (
    <button
      type="button"
      onClick={(e) => {
        e.stopPropagation();
        onMo();
      }}
      className="block w-full rounded border border-warn/50 bg-pill-warn-bg px-1.5 py-1 text-left text-[11px] leading-tight text-pill-warn-fg hover:ring-1 hover:ring-warn"
    >
      <span className="font-semibold tabular-nums">
        <Ban className="mr-1 inline h-3 w-3" aria-hidden />
        {gioCua(c.batDau)}–{gioCua(c.ketThuc)}
      </span>
      <span className="block truncate">{c.lyDo ?? t(`xepCa.chan.loai.${c.loai}`)}</span>
    </button>
  );
}

function TomTatGio({ gio }: { gio: GioMoCua[] }) {
  const t = useT();
  if (gio.length === 0) {
    return (
      <p className="flex items-center gap-2 rounded-control border border-warn/40 bg-pill-warn-bg px-3 py-2 text-sm text-pill-warn-fg">
        <AlertTriangle className="h-4 w-4 shrink-0" aria-hidden />
        {t('xepCa.chuaKhaiGio')}
      </p>
    );
  }
  return null;
}

function ChuThich({ caNhan }: { caNhan: boolean }) {
  const t = useT();
  const muc: [string, string][] = [
    ['bg-pill-ok-bg', 'xepCa.chuThich.ca'],
    ['bg-pill-muted-bg ring-1 ring-inset ring-line', 'xepCa.chuThich.khacClb'],
    ['bg-pill-warn-bg border border-warn/50', 'xepCa.chuThich.chan'],
    ['bg-pill-bad-bg', 'xepCa.chuThich.nghi'],
    ['border border-dashed border-warn', 'xepCa.chuThich.choDuyet'],
  ];
  return (
    <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-xs text-muted">
      {muc.map(([cls, k]) => (
        <span key={k} className="inline-flex items-center gap-1.5">
          <span className={cn('inline-block h-3 w-5 rounded', cls)} aria-hidden />
          {t(k)}
        </span>
      ))}
      <span className="inline-flex items-center gap-1.5">
        <AlertTriangle className="h-3 w-3 text-warn" aria-hidden />
        {t('xepCa.chuThich.ngoaiGio')}
      </span>
      <span className="inline-flex items-center gap-1.5">
        <AlertTriangle className="h-3 w-3 text-bad" aria-hidden />
        {t('xepCa.chuThich.trungNghi')}
      </span>
      <span>{t(caNhan ? 'xepCa.caNhan.bamO' : 'xepCa.chuThich.bamO')}</span>
    </div>
  );
}

function KetQuaPanel({ kq, tenNv, onDong }: { kq: KetQuaCa; tenNv: Map<string, string>; onDong: () => void }) {
  const t = useT();
  return (
    <div className="rounded-card border border-warn/40 bg-pill-warn-bg p-3 text-sm text-pill-warn-fg">
      <div className="mb-1 flex items-center justify-between gap-2">
        <span className="font-semibold">{t('xepCa.boQuaTieuDe', { so: kq.boQua.length, tao: kq.daTao })}</span>
        <button type="button" onClick={onDong} aria-label={t('xepCa.dong')}>
          <X className="h-4 w-4" aria-hidden />
        </button>
      </div>
      <ul className="max-h-40 list-disc space-y-0.5 overflow-y-auto pl-5">
        {kq.boQua.map((b, i) => (
          <li key={i}>
            {tenNv.get(b.nhanVienId) ?? b.nhanVienId} · {fmtDate(b.ngay)}: {b.lyDo}
          </li>
        ))}
      </ul>
    </div>
  );
}

/** Thanh thao tác cho các ô đang chọn: xếp ca (theo mẫu / giờ tay) hoặc chặn giờ. */
function ThanhXep({
  data,
  chon,
  onBoChon,
  onXong,
}: {
  data: BangCa;
  chon: Set<string>;
  onBoChon: () => void;
  onXong: (kq: KetQuaCa) => void;
}) {
  const t = useT();
  const [viec, setViec] = useState<'ca' | 'chan'>('ca');
  const [mauId, setMauId] = useState(data.mau[0]?.id ?? '');
  const [batDau, setBatDau] = useState('06:00');
  const [ketThuc, setKetThuc] = useState('14:00');
  const [nghi, setNghi] = useState('0');
  const [chanBd, setChanBd] = useState('12:00');
  const [chanKt, setChanKt] = useState('13:00');
  const [loai, setLoai] = useState<LoaiChan>('personal_busy');
  const [lyDo, setLyDo] = useState('');
  const [rieng, setRieng] = useState(data.cheDo === 'ca-nhan');
  const tao = useTaoCa(data.cheDo);
  const taoChan = useTaoChan(data.cheDo);
  const loi = loiXepCa(viec === 'ca' ? tao.error : taoChan.error, t);
  const dangGui = tao.isPending || taoChan.isPending;

  const thucHien = async () => {
    /* Gom theo nhân viên → ngày; mỗi nhân viên gửi một lệnh. */
    const theoNv = new Map<string, string[]>();
    chon.forEach((k) => {
      const [nv = '', ngay = ''] = k.split('|');
      theoNv.set(nv, [...(theoNv.get(nv) ?? []), ngay]);
    });
    const tong: KetQuaCa = { daTao: 0, boQua: [] };
    for (const [nv, ngays] of theoNv) {
      const kq =
        viec === 'ca'
          ? await tao.mutateAsync({
              locationId: data.clb.id,
              nhanVienIds: [nv],
              ngays,
              ...(mauId ? { mauId } : { batDau, ketThuc, nghiGiuaCaPhut: Number(nghi) || 0 }),
            })
          : await taoChan.mutateAsync({
              locationId: data.clb.id,
              nhanVienIds: [nv],
              ngays,
              batDau: chanBd,
              ketThuc: chanKt,
              loai,
              lyDo: lyDo.trim(),
              rieng,
            });
      tong.daTao += kq.daTao;
      tong.boQua.push(...kq.boQua);
    }
    toast.ok(t(viec === 'ca' ? 'xepCa.tb.daXep' : 'xepCa.tb.daChan', { so: tong.daTao, bo: tong.boQua.length }));
    onXong(tong);
  };

  return (
    <div className="sticky bottom-3 z-20 flex flex-wrap items-center gap-2 rounded-card border border-brand bg-surface p-3 shadow-lg">
      <span className="text-sm font-semibold text-ink">{t('xepCa.daChon', { so: chon.size })}</span>
      <div className="inline-flex rounded-control border border-line p-0.5" role="group" aria-label={t('xepCa.viec')}>
        {(['ca', 'chan'] as const).map((v) => (
          <button
            key={v}
            type="button"
            aria-pressed={viec === v}
            onClick={() => setViec(v)}
            className={cn('rounded px-2 py-1 text-xs font-semibold', viec === v ? 'bg-brand text-white' : 'text-muted hover:text-ink')}
          >
            {t(v === 'ca' ? 'xepCa.viecCa' : 'xepCa.viecChan')}
          </button>
        ))}
      </div>
      {viec === 'ca' ? (
        <>
          <select className="field h-9 w-auto py-1.5 text-sm" aria-label={t('xepCa.mauCa')} value={mauId} onChange={(e) => setMauId(e.target.value)}>
            {data.mau.map((m) => (
              <option key={m.id} value={m.id}>
                {m.ten} ({m.batDau}–{m.ketThuc}
                {m.quaDem ? ' +1' : ''})
              </option>
            ))}
            <option value="">{t('xepCa.gioTay')}…</option>
          </select>
          {!mauId ? (
            <>
              <input type="time" step={300} className="field h-9 w-auto py-1.5 text-sm" aria-label={t('xepCa.batDau')} value={batDau} onChange={(e) => setBatDau(e.target.value)} />
              <span className="text-muted">–</span>
              <input type="time" step={300} className="field h-9 w-auto py-1.5 text-sm" aria-label={t('xepCa.ketThuc')} value={ketThuc} onChange={(e) => setKetThuc(e.target.value)} />
              <label className="inline-flex items-center gap-1 text-sm text-ink">
                {t('xepCa.nghiGiuaCa')}
                <input type="number" min={0} max={240} step={5} className="field h-9 w-20 py-1.5 text-sm" value={nghi} onChange={(e) => setNghi(e.target.value)} />
              </label>
            </>
          ) : null}
        </>
      ) : (
        <>
          <select className="field h-9 w-auto py-1.5 text-sm" aria-label={t('xepCa.chan.loaiNhan')} value={loai} onChange={(e) => setLoai(e.target.value as LoaiChan)}>
            {LOAI_CHAN.map((l) => (
              <option key={l} value={l}>
                {t(`xepCa.chan.loai.${l}`)}
              </option>
            ))}
          </select>
          <input type="time" step={300} className="field h-9 w-auto py-1.5 text-sm" aria-label={t('xepCa.batDau')} value={chanBd} onChange={(e) => setChanBd(e.target.value)} />
          <span className="text-muted">–</span>
          <input type="time" step={300} className="field h-9 w-auto py-1.5 text-sm" aria-label={t('xepCa.ketThuc')} value={chanKt} onChange={(e) => setChanKt(e.target.value)} />
          <input
            className="field h-9 w-56 py-1.5 text-sm"
            aria-label={t('xepCa.chan.lyDo')}
            placeholder={t('xepCa.chan.lyDo')}
            maxLength={500}
            value={lyDo}
            onChange={(e) => setLyDo(e.target.value)}
          />
          <label className="inline-flex items-center gap-1 text-sm text-ink" title={t('xepCa.chan.riengGoiY')}>
            <input type="checkbox" checked={rieng} onChange={(e) => setRieng(e.target.checked)} />
            {t('xepCa.chan.riengNhan')}
          </label>
        </>
      )}
      <Button size="sm" disabled={dangGui || (viec === 'chan' && !lyDo.trim())} onClick={() => void thucHien().catch(() => undefined)}>
        {t(viec === 'ca' ? 'xepCa.xep' : 'xepCa.chan.tao')}
      </Button>
      <Button size="sm" variant="ghost" onClick={onBoChon}>
        {t('xepCa.boChon')}
      </Button>
      {loi ? <span className="w-full text-sm text-bad">{loi}</span> : null}
    </div>
  );
}
