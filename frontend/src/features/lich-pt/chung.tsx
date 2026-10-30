'use client';

import { useMemo, useState, type ReactNode } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import Link from 'next/link';
import { usePathname } from 'next/navigation';
import { CalendarClock, CalendarDays, ClipboardList, Package, UserCheck, CheckCircle2, XCircle, ShieldAlert, Repeat, Ban, BadgeCheck, Settings2 } from 'lucide-react';
import type { LucideIcon } from 'lucide-react';
import { Button, Drawer, FormField, HopThoai, Pill, type PillProps } from '@/components/ui';
import { useSession } from '@/components/auth/SessionProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDateTime } from '@/lib/format';
import { leadApi } from '@/features/lead/api';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { invalidateAffected } from '@/lib/query/keys';
import { cn } from '@/lib/utils';
import {
  loiCua,
  useCheckInPt,
  useDatCauHinhPt,
  useDatLichPt,
  useDoiLichPt,
  useGoiPt,
  useHoanThanhPt,
  useHuyPt,
  useOverridePt,
  useVangPt,
  useXacNhanPt,
} from './hooks';
import type { BuoiPt, DanhMucPt, GoiPt, LoaiBuoi, OverrideInput, TrangThaiBuoi } from './types';

/* Mảnh dùng chung của cụm Lịch PT: thanh tab, nhãn trạng thái, hộp thoại đặt lịch, luật thời gian
   và ngăn chi tiết buổi (xác nhận, check-in, hoàn thành, vắng, đổi lịch, huỷ, override). */

export const LICH_PT_GOC = '/lich-pt';

/* "Lịch làm của tôi" (STF-03, tác nhân PT): chỉ hiện với tài khoản đã gắn hồ sơ nhân viên. */
const TAB: readonly { href: string; khoa: string; icon: LucideIcon; canNhanVien?: boolean }[] = [
  { href: `${LICH_PT_GOC}/hom-nay`, khoa: 'lichPt.tab.homNay', icon: ClipboardList },
  { href: `${LICH_PT_GOC}/lich`, khoa: 'lichPt.tab.lich', icon: CalendarDays },
  { href: `${LICH_PT_GOC}/goi`, khoa: 'lichPt.tab.goi', icon: Package },
  { href: `${LICH_PT_GOC}/lich-lam`, khoa: 'lichPt.tab.lichLam', icon: CalendarClock, canNhanVien: true },
];

export function LichPtDau({ tieuDe, moTa, phai }: { tieuDe: string; moTa?: string; phai?: ReactNode }) {
  const t = useT();
  const pathname = usePathname();
  const coHoSo = Boolean(useSession().employeeId);
  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div className="min-w-0">
          <h1 className="text-2xl font-bold text-ink">{tieuDe}</h1>
          {moTa ? <p className="mt-0.5 text-sm text-muted">{moTa}</p> : null}
        </div>
        {phai ? <div className="flex flex-wrap items-center gap-2">{phai}</div> : null}
      </div>
      <nav aria-label={t('nav.lichPt')} className="flex gap-1 overflow-x-auto border-b border-line">
        {TAB.filter((x) => !x.canNhanVien || coHoSo).map(({ href, khoa, icon: Icon }) => {
          const chon = pathname === href;
          return (
            <Link
              key={href}
              href={href}
              aria-current={chon ? 'page' : undefined}
              className={cn(
                '-mb-px inline-flex shrink-0 items-center gap-1.5 border-b-2 px-3 py-2 text-sm font-medium',
                chon ? 'border-brand text-brand-ink' : 'border-transparent text-muted hover:text-ink',
              )}
            >
              <Icon className="h-4 w-4" aria-hidden />
              {t(khoa)}
            </Link>
          );
        })}
      </nav>
    </div>
  );
}

/* ───────────────────────── Luật thời gian ───────────────────────── */

/** Dòng tóm tắt luật đang áp dụng + nút sửa (Quản lý trở lên). Đặt ở vùng `phai` của LichPtDau. */
export function CauHinhNut({ danhMuc, locationId }: { danhMuc?: DanhMucPt; locationId?: string }) {
  const t = useT();
  const [mo, setMo] = useState(false);
  if (!danhMuc?.quyen.cauHinh) return null;
  return (
    <>
      <Button size="sm" variant="ghost" onClick={() => setMo(true)} title={t('lichPt.cauHinh.tieuDe')}>
        <Settings2 className="h-4 w-4" aria-hidden />
        {t('lichPt.cauHinh.nut')}
      </Button>
      {mo ? <CauHinhDialog danhMuc={danhMuc} locationId={locationId} onClose={() => setMo(false)} /> : null}
    </>
  );
}

function CauHinhDialog({ danhMuc, locationId, onClose }: { danhMuc: DanhMucPt; locationId?: string; onClose: () => void }) {
  const t = useT();
  const ch = danhMuc.cauHinh;
  const [canXacNhan, setCanXacNhan] = useState(ch.canXacNhan);
  const [mo, setMo] = useState(String(ch.moCheckInTruocPhut));
  const [anHan, setAnHan] = useState(String(ch.anHanPhut));
  const [theoGoi, setTheoGoi] = useState(ch.hanDoiLichPhut === undefined);
  const [hanGio, setHanGio] = useState(ch.hanDoiLichPhut === undefined ? '12' : String(ch.hanDoiLichPhut / 60));
  const luu = useDatCauHinhPt();
  const tenClb = locationId ? danhMuc.clb.find((c) => c.id === locationId)?.ten : undefined;
  const so = (v: string) => (v.trim() === '' ? NaN : Number(v));
  const hopLe = Number.isInteger(so(mo)) && Number.isInteger(so(anHan)) && (theoGoi || so(hanGio) >= 0);

  return (
    <HopThoai open onOpenChange={(o) => (!o ? onClose() : undefined)} title={t('lichPt.cauHinh.tieuDe')} size="lg">
      <form
        className="space-y-4"
        onSubmit={(e) => {
          e.preventDefault();
          luu.mutate(
            {
              locationId,
              canXacNhan,
              moCheckInTruocPhut: so(mo),
              anHanPhut: so(anHan),
              hanDoiLichPhut: theoGoi ? null : Math.round(so(hanGio) * 60),
            },
            { onSuccess: onClose },
          );
        }}
      >
        <p className="rounded-control bg-brand-tint px-3 py-2 text-sm text-ink">
          {tenClb
            ? t(ch.rieng ? 'lichPt.cauHinh.phamViClbRieng' : 'lichPt.cauHinh.phamViClbMoi', { clb: tenClb })
            : t('lichPt.cauHinh.phamViChung')}
        </p>

        <label className="flex items-start gap-2 text-sm text-ink">
          <input type="checkbox" className="mt-0.5" checked={canXacNhan} onChange={(e) => setCanXacNhan(e.target.checked)} />
          <span>
            <span className="font-medium">{t('lichPt.cauHinh.canXacNhan')}</span>
            <span className="block text-xs text-muted">{t('lichPt.cauHinh.canXacNhanGoiY')}</span>
          </span>
        </label>

        <div className="grid gap-3 sm:grid-cols-2">
          <FormField label={t('lichPt.cauHinh.moCheckIn')} htmlFor="ch-mo" hint={t('lichPt.cauHinh.moCheckInGoiY')}>
            <input id="ch-mo" type="number" min={0} max={1440} step={5} className="field text-sm" value={mo} onChange={(e) => setMo(e.target.value)} />
          </FormField>
          <FormField label={t('lichPt.cauHinh.anHan')} htmlFor="ch-an" hint={t('lichPt.cauHinh.anHanGoiY')}>
            <input id="ch-an" type="number" min={0} max={240} step={5} className="field text-sm" value={anHan} onChange={(e) => setAnHan(e.target.value)} />
          </FormField>
        </div>

        <fieldset className="space-y-2">
          <legend className="text-sm font-medium text-ink">{t('lichPt.cauHinh.hanDoiLich')}</legend>
          <label className="flex items-center gap-2 text-sm text-ink">
            <input type="radio" name="han-doi" checked={theoGoi} onChange={() => setTheoGoi(true)} />
            {t('lichPt.cauHinh.theoGoi')}
          </label>
          <label className="flex flex-wrap items-center gap-2 text-sm text-ink">
            <input type="radio" name="han-doi" checked={!theoGoi} onChange={() => setTheoGoi(false)} />
            {t('lichPt.cauHinh.truoc')}
            <input
              type="number"
              min={0}
              max={168}
              step={0.5}
              aria-label={t('lichPt.cauHinh.soGio')}
              className="field h-8 w-24 py-1 text-sm"
              value={hanGio}
              disabled={theoGoi}
              onChange={(e) => setHanGio(e.target.value)}
            />
            {t('lichPt.cauHinh.gioTruocGioTap')}
          </label>
          <p className="text-xs text-muted">{t('lichPt.cauHinh.hanDoiLichGoiY')}</p>
        </fieldset>

        {luu.error ? <p className="text-sm text-bad">{loiCua(luu.error, t)}</p> : null}
        <div className="flex justify-end gap-2 pt-1">
          <Button type="button" variant="ghost" onClick={onClose}>
            {t('lichPt.dong')}
          </Button>
          <Button type="submit" disabled={!hopLe || luu.isPending}>
            {t('lichPt.cauHinh.luu')}
          </Button>
        </div>
      </form>
    </HopThoai>
  );
}

const pad2 = (n: number) => String(n).padStart(2, '0');

export function gio(iso: string): string {
  const d = new Date(iso);
  return `${pad2(d.getHours())}:${pad2(d.getMinutes())}`;
}

/** Date → giá trị ô datetime-local (giờ máy). */
export function oGio(d: Date): string {
  return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}T${pad2(d.getHours())}:${pad2(d.getMinutes())}`;
}

/** Mốc tròn 30 phút kế tiếp. */
export function gioGoiY(now = new Date()): Date {
  const d = new Date(now.getTime() + 30 * 60_000);
  d.setMinutes(d.getMinutes() < 30 ? 30 : 60, 0, 0);
  return d;
}

const TONE: Record<TrangThaiBuoi, PillProps['tone']> = {
  pending: 'default',
  confirmed: 'default',
  checked_in: 'warn',
  completed: 'ok',
  no_show: 'bad',
  cancelled: 'default',
};

export function TrangThaiPill({ b }: { b: Pick<BuoiPt, 'trangThai' | 'laTapThu' | 'loaiBuoi'> }) {
  const t = useT();
  return (
    <Pill tone={TONE[b.trangThai]} className={cn('shrink-0 whitespace-nowrap', b.trangThai === 'cancelled' && 'opacity-60')}>
      {t(`lichPt.trangThai.${b.trangThai}`)}
      {b.loaiBuoi && b.loaiBuoi !== 'goi' ? ` · ${t(`lichPt.loaiBuoi.${b.loaiBuoi}`)}` : b.laTapThu ? ` · ${t('lichPt.tapThu')}` : ''}
    </Pill>
  );
}

/** Vạch màu bên trái thẻ buổi. */
export function mauBuoi(b: Pick<BuoiPt, 'trangThai' | 'laTapThu'>): string {
  if (b.trangThai === 'completed') return 'border-l-ok';
  if (b.trangThai === 'no_show') return 'border-l-bad';
  if (b.trangThai === 'cancelled') return 'border-l-line';
  if (b.trangThai === 'checked_in') return 'border-l-warn';
  return b.laTapThu ? 'border-l-alt' : 'border-l-brand';
}

/* ───────────────────────── Đặt lịch ───────────────────────── */

export interface DatLichMacDinh {
  goi?: GoiPt;
  hlvId?: string;
  batDau?: Date;
}

/** Hộp thoại đặt buổi PT: chọn gói (hội viên), HLV, giờ, thời lượng. */
export function DatLichDialog({
  danhMuc,
  locationId,
  macDinh,
  onClose,
}: {
  danhMuc?: DanhMucPt;
  locationId?: string;
  macDinh: DatLichMacDinh;
  onClose: () => void;
}) {
  const t = useT();
  const [tim, setTim] = useState('');
  /* SRS v2.2 — loại hình tập luyện: buổi trong gói / buổi tặng (hội viên có gói PT) hoặc tập thử F0 / FA
     (khách tiềm năng, không cần gói — đặt qua Lead). */
  const [loai, setLoai] = useState<LoaiBuoi>('goi');
  const laThu = loai === 'f0' || loai === 'fa';
  const goiQ = useGoiPt({ locationId, search: tim.trim() || undefined }, !macDinh.goi && !laThu);
  const [goi, setGoi] = useState<GoiPt | undefined>(macDinh.goi);
  const [hlvId, setHlvId] = useState(macDinh.hlvId ?? macDinh.goi?.hlvPhuTrachId ?? '');
  const [batDau, setBatDau] = useState(oGio(macDinh.batDau ?? gioGoiY()));
  const [thoiLuong, setThoiLuong] = useState(60);
  const [ghiChu, setGhiChu] = useState('');
  const dat = useDatLichPt();
  const [lead, setLead] = useState<{ id: string; ten: string; sdt?: string } | null>(null);
  const leadQ = useQuery({
    queryKey: ['lich-pt', 'lead-tap-thu', locationId, tim.trim()],
    queryFn: () => leadApi.list({ page: 1, pageSize: 20, search: tim.trim() || undefined, locationId }),
    enabled: laThu && !lead,
  });
  const qc = useQueryClient();
  const baoLoi = useBaoLoiGhi();
  const datThu = useMutation({
    mutationFn: () =>
      leadApi.datTapThu(lead?.id as string, {
        loai: 'pt',
        batDau: new Date(batDau).toISOString(),
        hlvId,
        locationId,
        lanThu: loai === 'fa' ? 'fa' : 'f0',
      }),
    onSuccess: () => {
      void invalidateAffected(qc, 'leadThayDoi');
      void invalidateAffected(qc, 'vaoCua');
      onClose();
    },
    onError: baoLoi,
  });

  const dsGoi = (goiQ.data ?? []).filter((g) => g.datDuoc && (loai !== 'tang' || (g.buoiTangConLai ?? 0) > 0));
  const dsLead = (leadQ.data?.items ?? []).filter((l) => l.stage !== 'won' && l.stage !== 'lost');
  const hlv = danhMuc?.hlv.filter((h) => !goi || laThu || h.locationIds.includes(goi.locationId)) ?? [];
  const loi = laThu ? datThu.error : dat.error;

  return (
    <HopThoai open onOpenChange={(o) => (!o ? onClose() : undefined)} title={t('lichPt.dat.tieuDe')} size="lg">
      <form
        className="space-y-3"
        onSubmit={(e) => {
          e.preventDefault();
          if (laThu) {
            if (lead) datThu.mutate();
            return;
          }
          if (!goi) return;
          dat.mutate(
            {
              entitlementId: goi.entitlementId,
              participantId: goi.participantId,
              hlvId,
              batDau,
              thoiLuongPhut: thoiLuong,
              ghiChu: ghiChu.trim() || undefined,
              loaiBuoi: loai === 'tang' ? 'tang' : 'goi',
            },
            { onSuccess: onClose },
          );
        }}
      >
        <div className="grid grid-cols-2 gap-1.5 sm:grid-cols-4" role="radiogroup" aria-label={t('lichPt.loaiBuoi.nhan')}>
          {(['goi', 'tang', 'f0', 'fa'] as const).map((x) => (
            <button
              key={x}
              type="button"
              role="radio"
              aria-checked={loai === x}
              disabled={Boolean(macDinh.goi) && (x === 'f0' || x === 'fa')}
              onClick={() => {
                setLoai(x);
                setTim('');
              }}
              className={cn(
                'rounded-control border px-2 py-1.5 text-left text-xs disabled:opacity-40',
                loai === x ? 'border-brand bg-brand-soft ring-1 ring-brand' : 'border-line bg-surface hover:border-brand/50',
              )}
            >
              <span className="block font-semibold text-ink">{t(`lichPt.loaiBuoi.${x}`)}</span>
              <span className="block text-[11px] text-muted">{t(`lichPt.loaiBuoi.goiY.${x}`)}</span>
            </button>
          ))}
        </div>

        {laThu ? (
          lead ? (
            <div className="flex items-start justify-between gap-3 rounded-control border border-line bg-brand-tint px-3 py-2">
              <div className="min-w-0 text-sm">
                <div className="font-semibold text-ink">{lead.ten}</div>
                <div className="text-xs text-muted">
                  {lead.sdt} · {t(`lichPt.loaiBuoi.${loai}`)}
                </div>
              </div>
              <Button type="button" size="sm" variant="ghost" onClick={() => setLead(null)}>
                {t('lichPt.dat.doiGoi')}
              </Button>
            </div>
          ) : (
            <FormField label={t('lichPt.dat.chonLead')} htmlFor="pt-tim-lead" required>
              <input
                id="pt-tim-lead"
                className="field text-sm"
                placeholder={t('lichPt.dat.timLead')}
                value={tim}
                onChange={(e) => setTim(e.target.value)}
              />
              <div className="mt-1 max-h-56 overflow-y-auto rounded-control border border-line">
                {dsLead.length === 0 ? (
                  <p className="p-3 text-sm text-muted">{leadQ.isLoading ? t('lichPt.dangTai') : t('lichPt.dat.khongCoLead')}</p>
                ) : (
                  dsLead.map((l) => (
                    <button
                      key={l.id}
                      type="button"
                      onClick={() => setLead({ id: l.id, ten: l.khachHang.hoTen, sdt: l.khachHang.soDienThoai ?? undefined })}
                      className="flex w-full items-center justify-between gap-2 border-b border-line px-3 py-2 text-left text-sm last:border-b-0 hover:bg-brand-tint"
                    >
                      <span className="font-medium text-ink">{l.khachHang.hoTen}</span>
                      <span className="text-xs text-muted">{l.khachHang.soDienThoai}</span>
                    </button>
                  ))
                )}
              </div>
            </FormField>
          )
        ) : goi ? (
          <div className="flex items-start justify-between gap-3 rounded-control border border-line bg-brand-tint px-3 py-2">
            <div className="min-w-0 text-sm">
              <div className="font-semibold text-ink">{goi.khachTen}</div>
              <div className="text-xs text-muted">
                {goi.maGoi} · {goi.tenDichVu} · {goi.khongGioiHan ? t('lichPt.khongGioiHan') : t('lichPt.conBuoi', { so: goi.khaDung ?? 0 })}
                {goi.buoiTang ? ` · ${t('lichPt.conBuoiTang', { so: goi.buoiTangConLai ?? 0, tong: goi.buoiTang })}` : ''}
              </div>
              {loai === 'tang' && !(goi.buoiTangConLai ?? 0) ? (
                <div className="text-xs text-bad">{t('lichPt.dat.hetBuoiTang')}</div>
              ) : null}
            </div>
            {!macDinh.goi ? (
              <Button type="button" size="sm" variant="ghost" onClick={() => setGoi(undefined)}>
                {t('lichPt.dat.doiGoi')}
              </Button>
            ) : null}
          </div>
        ) : (
          <FormField label={t('lichPt.dat.chonGoi')} htmlFor="pt-tim" required>
            <input
              id="pt-tim"
              className="field text-sm"
              placeholder={t('lichPt.dat.timGoi')}
              value={tim}
              onChange={(e) => setTim(e.target.value)}
            />
            <div className="mt-1 max-h-56 overflow-y-auto rounded-control border border-line">
              {dsGoi.length === 0 ? (
                <p className="p-3 text-sm text-muted">{goiQ.isLoading ? t('lichPt.dangTai') : t('lichPt.dat.khongCoGoi')}</p>
              ) : (
                dsGoi.map((g) => (
                  <button
                    key={`${g.entitlementId}-${g.participantId}`}
                    type="button"
                    onClick={() => {
                      setGoi(g);
                      if (!hlvId && g.hlvPhuTrachId) setHlvId(g.hlvPhuTrachId);
                    }}
                    className="flex w-full items-center justify-between gap-2 border-b border-line px-3 py-2 text-left text-sm last:border-b-0 hover:bg-brand-tint"
                  >
                    <span className="min-w-0">
                      <span className="font-medium text-ink">{g.khachTen}</span>
                      <span className="ml-2 text-xs text-muted">
                        {g.maGoi} · {g.hlvPhuTrachTen ?? t('lichPt.chuaCoHlv')}
                      </span>
                    </span>
                    <span className="shrink-0 text-xs font-semibold tabular-nums text-brand-ink">
                      {g.khongGioiHan ? '∞' : t('lichPt.conBuoi', { so: g.khaDung ?? 0 })}
                    </span>
                  </button>
                ))
              )}
            </div>
          </FormField>
        )}

        <div className="grid gap-3 sm:grid-cols-2">
          <FormField label={t('lichPt.hlv')} htmlFor="pt-hlv" required>
            <select id="pt-hlv" className="field text-sm" value={hlvId} onChange={(e) => setHlvId(e.target.value)} required>
              <option value="">{t('lichPt.dat.chonHlv')}</option>
              {hlv.map((h) => (
                <option key={h.id} value={h.id}>
                  {h.hoTen}
                  {goi?.hlvPhuTrachId === h.id ? ` (${t('lichPt.phuTrach')})` : ''}
                </option>
              ))}
            </select>
          </FormField>
          <FormField label={t('lichPt.dat.batDau')} htmlFor="pt-bd" required>
            <input id="pt-bd" type="datetime-local" className="field text-sm" value={batDau} onChange={(e) => setBatDau(e.target.value)} required />
          </FormField>
          <FormField label={t('lichPt.dat.thoiLuong')} htmlFor="pt-tl">
            <select id="pt-tl" className="field text-sm" value={thoiLuong} onChange={(e) => setThoiLuong(Number(e.target.value))}>
              {[45, 60, 90, 120].map((p) => (
                <option key={p} value={p}>
                  {t('lichPt.phut', { so: p })}
                </option>
              ))}
            </select>
          </FormField>
          <FormField label={t('lichPt.ghiChu')} htmlFor="pt-gc">
            <input id="pt-gc" className="field text-sm" value={ghiChu} onChange={(e) => setGhiChu(e.target.value)} />
          </FormField>
        </div>

        {loi ? <p className="text-sm text-bad">{loiCua(loi, t)}</p> : null}
        <div className="flex justify-end gap-2 pt-1">
          <Button type="button" variant="ghost" onClick={onClose}>
            {t('lichPt.dong')}
          </Button>
          <Button type="submit" disabled={(laThu ? !lead : !goi) || !hlvId || dat.isPending || datThu.isPending}>
            {t('lichPt.dat.xacNhan')}
          </Button>
        </div>
      </form>
    </HopThoai>
  );
}

/* ───────────────────────── Ngăn chi tiết buổi ───────────────────────── */

type Form = null | 'doi-lich' | 'huy' | 'override' | 'hoan-thanh' | 'vang';

export function BuoiDrawer({ b, danhMuc, onClose }: { b: BuoiPt | null; danhMuc?: DanhMucPt; onClose: () => void }) {
  const t = useT();
  const [form, setForm] = useState<Form>(null);
  const [boId, setBoId] = useState<string | null>(null);
  if ((b?.id ?? null) !== boId) {
    setBoId(b?.id ?? null);
    setForm(null);
  }
  const checkIn = useCheckInPt();
  const xacNhan = useXacNhanPt();
  if (!b) return null;
  const co = (k: BuoiPt['thaoTac'][number]) => b.thaoTac.includes(k);

  return (
    <Drawer open onOpenChange={(o) => (!o ? onClose() : undefined)} title={b.khachTen} description={`${b.maGoi ?? ''} ${b.tenDichVu ?? ''}`}>
      <div className="space-y-4">
        <dl className="grid grid-cols-[8rem_1fr] gap-x-3 gap-y-1.5 text-sm">
          <dt className="text-muted">{t('lichPt.cot.gio')}</dt>
          <dd className="font-medium tabular-nums text-ink">
            {fmtDateTime(b.batDau)} – {gio(b.ketThuc)}
          </dd>
          <dt className="text-muted">{t('lichPt.hlv')}</dt>
          <dd>{b.hlvTen ?? '—'}</dd>
          <dt className="text-muted">{t('lichPt.cot.clb')}</dt>
          <dd>{b.locationTen}</dd>
          <dt className="text-muted">{t('lichPt.cot.trangThai')}</dt>
          <dd className="flex flex-wrap items-center gap-2">
            <TrangThaiPill b={b} />
            {b.daTruBuoi ? <span className="text-xs text-muted">{t('lichPt.daTruBuoi')}</span> : null}
          </dd>
          {b.conLai !== undefined ? (
            <>
              <dt className="text-muted">{t('lichPt.cot.conLai')}</dt>
              <dd className="tabular-nums">{t('lichPt.conBuoi', { so: b.conLai })}</dd>
            </>
          ) : null}
          {b.soDienThoai ? (
            <>
              <dt className="text-muted">{t('lichPt.sdt')}</dt>
              <dd className="tabular-nums">{b.soDienThoai}</dd>
            </>
          ) : null}
          {b.hanCheckIn ? (
            <>
              <dt className="text-muted">{t('lichPt.hanCheckIn')}</dt>
              <dd className="tabular-nums">{fmtDateTime(b.hanCheckIn)}</dd>
            </>
          ) : null}
          {b.hanDoiLich && new Date(b.hanDoiLich).getTime() < new Date(b.batDau).getTime() ? (
            <>
              <dt className="text-muted">{t('lichPt.hanDoiLich')}</dt>
              <dd className="tabular-nums">{fmtDateTime(b.hanDoiLich)}</dd>
            </>
          ) : null}
          {b.checkInLuc ? (
            <>
              <dt className="text-muted">{t('lichPt.checkInLuc')}</dt>
              <dd className="tabular-nums">{fmtDateTime(b.checkInLuc)}</dd>
            </>
          ) : null}
          {b.ghiChu ? (
            <>
              <dt className="text-muted">{t('lichPt.ghiChu')}</dt>
              <dd>{b.ghiChu}</dd>
            </>
          ) : null}
        </dl>

        {b.laTapThu ? <p className="rounded-control bg-pill-alt-bg px-3 py-2 text-sm text-pill-alt-fg">{t('lichPt.laTapThuGoiY')}</p> : null}

        {b.thaoTac.length > 0 ? (
          <div className="flex flex-wrap gap-2">
            {co('xac-nhan') ? (
              <Button size="sm" disabled={xacNhan.isPending} onClick={() => xacNhan.mutate(b.id)}>
                <BadgeCheck className="h-3.5 w-3.5" aria-hidden />
                {t('lichPt.tt.xac-nhan')}
              </Button>
            ) : null}
            {co('check-in') ? (
              <Button size="sm" disabled={checkIn.isPending} onClick={() => checkIn.mutate(b.id)}>
                <UserCheck className="h-3.5 w-3.5" aria-hidden />
                {t('lichPt.tt.check-in')}
              </Button>
            ) : null}
            {co('hoan-thanh') ? (
              <Button size="sm" variant={form === 'hoan-thanh' ? 'subtle' : 'primary'} onClick={() => setForm('hoan-thanh')}>
                <CheckCircle2 className="h-3.5 w-3.5" aria-hidden />
                {t('lichPt.tt.hoan-thanh')}
              </Button>
            ) : null}
            {co('vang') ? (
              <Button size="sm" variant="ghost" onClick={() => setForm('vang')}>
                <XCircle className="h-3.5 w-3.5" aria-hidden />
                {t('lichPt.tt.vang')}
              </Button>
            ) : null}
            {co('doi-lich') ? (
              <Button size="sm" variant="ghost" onClick={() => setForm('doi-lich')}>
                <Repeat className="h-3.5 w-3.5" aria-hidden />
                {t('lichPt.tt.doi-lich')}
              </Button>
            ) : null}
            {co('huy') ? (
              <Button size="sm" variant="ghost" onClick={() => setForm('huy')}>
                <Ban className="h-3.5 w-3.5" aria-hidden />
                {t('lichPt.tt.huy')}
              </Button>
            ) : null}
            {co('override') ? (
              <Button size="sm" variant="ghost" onClick={() => setForm('override')}>
                <ShieldAlert className="h-3.5 w-3.5" aria-hidden />
                {t('lichPt.tt.override')}
              </Button>
            ) : null}
          </div>
        ) : null}
        {checkIn.error || xacNhan.error ? <p className="text-sm text-bad">{loiCua(checkIn.error ?? xacNhan.error, t)}</p> : null}
        {b.trangThai === 'pending' ? <p className="text-xs text-muted">{t('lichPt.goiY.choXacNhan')}</p> : null}
        {/* Phản hồi 30/10: Hoàn thành chỉ mở khi buổi đã hết giờ — nói trước giờ mở để khỏi tưởng thiếu nút. */}
        {b.trangThai === 'checked_in' && !co('hoan-thanh') ? (
          <p className="text-xs text-muted">{t('lichPt.goiY.hoanThanhLuc', { gio: gio(b.ketThuc) })}</p>
        ) : null}

        {form === 'hoan-thanh' || form === 'vang' ? (
          <KetThucForm key={form} b={b} loai={form} onXong={() => setForm(null)} />
        ) : null}
        {form === 'doi-lich' ? <DoiLichForm b={b} danhMuc={danhMuc} onXong={() => setForm(null)} /> : null}
        {form === 'huy' ? <HuyForm b={b} onXong={() => setForm(null)} /> : null}
        {form === 'override' ? <OverrideForm b={b} onXong={() => setForm(null)} /> : null}
      </div>
    </Drawer>
  );
}

function KhungForm({ tieuDe, children }: { tieuDe: string; children: ReactNode }) {
  return (
    <div className="space-y-3 rounded-card border border-line bg-surface p-3">
      <h3 className="text-sm font-semibold text-ink">{tieuDe}</h3>
      {children}
    </div>
  );
}

function KetThucForm({ b, loai, onXong }: { b: BuoiPt; loai: 'hoan-thanh' | 'vang'; onXong: () => void }) {
  const t = useT();
  const [ghiChu, setGhiChu] = useState('');
  const xong = useHoanThanhPt();
  const vang = useVangPt();
  const m = loai === 'hoan-thanh' ? xong : vang;
  return (
    <KhungForm tieuDe={t(`lichPt.tt.${loai}`)}>
      <p className="text-xs text-muted">{t(loai === 'hoan-thanh' ? 'lichPt.goiY.hoanThanh' : 'lichPt.goiY.vang')}</p>
      <input className="field text-sm" placeholder={t('lichPt.ghiChu')} value={ghiChu} onChange={(e) => setGhiChu(e.target.value)} />
      {m.error ? <p className="text-sm text-bad">{loiCua(m.error, t)}</p> : null}
      <div className="flex justify-end">
        <Button
          size="sm"
          variant={loai === 'vang' ? 'danger' : 'primary'}
          disabled={m.isPending}
          onClick={() => m.mutate({ id: b.id, ghiChu: ghiChu.trim() || undefined }, { onSuccess: onXong })}
        >
          {t('lichPt.xacNhan')}
        </Button>
      </div>
    </KhungForm>
  );
}

function DoiLichForm({ b, danhMuc, onXong }: { b: BuoiPt; danhMuc?: DanhMucPt; onXong: () => void }) {
  const t = useT();
  const [batDau, setBatDau] = useState(oGio(new Date(b.batDau)));
  const [hlvId, setHlvId] = useState(b.hlvId ?? '');
  const [lyDo, setLyDo] = useState('');
  const doi = useDoiLichPt();
  const hlv = danhMuc?.hlv.filter((h) => h.locationIds.includes(b.locationId)) ?? [];
  return (
    <KhungForm tieuDe={t('lichPt.tt.doi-lich')}>
      <div className="grid gap-2 sm:grid-cols-2">
        <input type="datetime-local" aria-label={t('lichPt.dat.batDau')} className="field text-sm" value={batDau} onChange={(e) => setBatDau(e.target.value)} />
        <select aria-label={t('lichPt.hlv')} className="field text-sm" value={hlvId} onChange={(e) => setHlvId(e.target.value)}>
          {hlv.map((h) => (
            <option key={h.id} value={h.id}>
              {h.hoTen}
            </option>
          ))}
        </select>
      </div>
      <input className="field text-sm" placeholder={t('lichPt.lyDoBatBuoc')} value={lyDo} onChange={(e) => setLyDo(e.target.value)} />
      {doi.error ? <p className="text-sm text-bad">{loiCua(doi.error, t)}</p> : null}
      <div className="flex justify-end">
        <Button
          size="sm"
          disabled={doi.isPending || !lyDo.trim()}
          onClick={() =>
            doi.mutate(
              { id: b.id, input: { batDau, hlvId: hlvId || undefined, lyDo: lyDo.trim() } },
              { onSuccess: onXong },
            )
          }
        >
          {t('lichPt.xacNhan')}
        </Button>
      </div>
    </KhungForm>
  );
}

function HuyForm({ b, onXong }: { b: BuoiPt; onXong: () => void }) {
  const t = useT();
  const [lyDo, setLyDo] = useState('');
  const huy = useHuyPt();
  return (
    <KhungForm tieuDe={t('lichPt.tt.huy')}>
      <p className="text-xs text-muted">{t('lichPt.goiY.huy')}</p>
      <input className="field text-sm" placeholder={t('lichPt.lyDoBatBuoc')} value={lyDo} onChange={(e) => setLyDo(e.target.value)} />
      {huy.error ? <p className="text-sm text-bad">{loiCua(huy.error, t)}</p> : null}
      <div className="flex justify-end">
        <Button size="sm" variant="danger" disabled={huy.isPending || !lyDo.trim()} onClick={() => huy.mutate({ id: b.id, ghiChu: lyDo.trim() }, { onSuccess: onXong })}>
          {t('lichPt.xacNhanHuy')}
        </Button>
      </div>
    </KhungForm>
  );
}

const TT_OVERRIDE: OverrideInput['trangThai'][] = ['confirmed', 'checked_in', 'completed', 'no_show', 'cancelled'];

function OverrideForm({ b, onXong }: { b: BuoiPt; onXong: () => void }) {
  const t = useT();
  const [trangThai, setTrangThai] = useState<OverrideInput['trangThai']>(b.trangThai === 'pending' ? 'confirmed' : b.trangThai);
  const [buoi, setBuoi] = useState<OverrideInput['buoi']>('giu');
  const [lyDo, setLyDo] = useState('');
  const ovr = useOverridePt();
  const cachBuoi = useMemo(() => (b.daTruBuoi ? (['giu', 'hoan'] as const) : (['giu', 'tru'] as const)), [b.daTruBuoi]);
  return (
    <KhungForm tieuDe={t('lichPt.tt.override')}>
      <p className="text-xs text-warn">{t('lichPt.goiY.override')}</p>
      <div className="grid gap-2 sm:grid-cols-2">
        <select aria-label={t('lichPt.cot.trangThai')} className="field text-sm" value={trangThai} onChange={(e) => setTrangThai(e.target.value as OverrideInput['trangThai'])}>
          {TT_OVERRIDE.map((s) => (
            <option key={s} value={s}>
              {t(`lichPt.trangThai.${s}`)}
            </option>
          ))}
        </select>
        <select aria-label={t('lichPt.override.buoi')} className="field text-sm" value={buoi} onChange={(e) => setBuoi(e.target.value as OverrideInput['buoi'])}>
          {cachBuoi.map((c) => (
            <option key={c} value={c}>
              {t(`lichPt.override.${c}`)}
            </option>
          ))}
        </select>
      </div>
      <textarea className="field min-h-16 text-sm" placeholder={t('lichPt.override.lyDo')} value={lyDo} onChange={(e) => setLyDo(e.target.value)} />
      {ovr.error ? <p className="text-sm text-bad">{loiCua(ovr.error, t)}</p> : null}
      <div className="flex justify-end">
        <Button
          size="sm"
          disabled={ovr.isPending || lyDo.trim().length < 5}
          onClick={() => ovr.mutate({ id: b.id, input: { trangThai, buoi, lyDo: lyDo.trim() } }, { onSuccess: onXong })}
        >
          {t('lichPt.xacNhan')}
        </Button>
      </div>
    </KhungForm>
  );
}
