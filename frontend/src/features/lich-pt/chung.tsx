'use client';

import { useMemo, useState, type ReactNode } from 'react';
import { useQuery } from '@tanstack/react-query';
import Link from 'next/link';
import { usePathname } from 'next/navigation';
import { CalendarClock, CalendarDays, ClipboardList, Package, UserCheck, CheckCircle2, XCircle, ShieldAlert, Repeat, Ban, BadgeCheck, ScanFace, Settings2, Sparkles, Star } from 'lucide-react';
import type { LucideIcon } from 'lucide-react';
import { Button, ChonMot, Drawer, FormField, HopThoai, NgayGioInput, NhomChon, Pill, type PillProps, VungNhap } from '@/components/ui';
import { useSession } from '@/components/auth/SessionProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDate, fmtDateTime } from '@/lib/format';
import { useDebouncedValue } from '@/lib/hooks/useDebouncedValue';
import { leadApi } from '@/features/lead/api';
import { ApiError } from '@/lib/api';
import { cn } from '@/lib/utils';
import { CoachWeekGrid } from './CoachWeekGrid';
import { FaceCheckInDialog } from './FaceCheckInDialog';
import {
  loiCua,
  useCheckInPt,
  useDatCauHinhPt,
  useDatLichPt,
  useDatTapThuPt,
  useDoiLichPt,
  useGoiPt,
  useHoanThanhPt,
  useHoiVienTapThu,
  useHuyPt,
  useOverridePt,
  useVangPt,
  useXacNhanPt,
} from './hooks';
import type { BuoiPt, BuoiThuHoiVien, DanhMucPt, GoiPt, HoiVienTapThu, LoaiBuoi, OverrideInput, TrangThaiBuoi } from './types';

/* Mảnh dùng chung của cụm Lịch PT: thanh tab, nhãn trạng thái, hộp thoại đặt lịch, luật thời gian
   và ngăn chi tiết buổi (xác nhận, check-in, hoàn thành, vắng, đổi lịch, huỷ, override). */

export const LICH_PT_GOC = '/lich-pt';

/* "Lịch làm của tôi" (STF-03, tác nhân PT): chỉ hiện với tài khoản đã gắn hồ sơ nhân viên. */
const TAB: readonly { href: string; khoa: string; icon: LucideIcon; canNhanVien?: boolean }[] = [
  { href: `${LICH_PT_GOC}/hom-nay`, khoa: 'lichPt.tab.homNay', icon: ClipboardList },
  { href: `${LICH_PT_GOC}/lich`, khoa: 'lichPt.tab.lich', icon: CalendarDays },
  { href: `${LICH_PT_GOC}/goi`, khoa: 'lichPt.tab.goi', icon: Package },
  { href: `${LICH_PT_GOC}/tap-thu`, khoa: 'lichPt.tab.tapThu', icon: Sparkles },
  { href: `${LICH_PT_GOC}/ratings`, khoa: 'lichPt.tab.ratings', icon: Star },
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
  const [truHuy, setTruHuy] = useState(ch.huyMuonTruBuoi === true);
  const [hanHuyGio, setHanHuyGio] = useState(ch.hanHuyPhut === undefined ? '12' : String(ch.hanHuyPhut / 60));
  const [maxAdvance, setMaxAdvance] = useState(String(ch.maxAdvanceDays));
  const [maxDaily, setMaxDaily] = useState(String(ch.maxDailySessions));
  const [minSession, setMinSession] = useState(String(ch.minSessionMinutes));
  const [gap, setGap] = useState(String(ch.sessionGapMinutes));
  const [allowOtherCoach, setAllowOtherCoach] = useState(ch.allowOtherCoach);
  const luu = useDatCauHinhPt();
  const tenClb = locationId ? danhMuc.clb.find((c) => c.id === locationId)?.ten : undefined;
  const so = (v: string) => (v.trim() === '' ? NaN : Number(v));
  const inRange = (v: string, min: number, max: number) => Number.isInteger(so(v)) && so(v) >= min && so(v) <= max;
  const hopLe = Number.isInteger(so(mo)) && Number.isInteger(so(anHan)) && (theoGoi || so(hanGio) >= 0) && (!truHuy || (so(hanHuyGio) > 0 && so(hanHuyGio) <= 168)) &&
    inRange(maxAdvance, 1, 365) && inRange(maxDaily, 1, 20) && inRange(minSession, 15, 240) && inRange(gap, 0, 240);

  return (
    <HopThoai open onOpenChange={(o) => (!o ? onClose() : undefined)} title={t('lichPt.cauHinh.tieuDe')} size="lg" focusODau>
      <VungNhap>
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
              huyMuonTruBuoi: truHuy,
              hanHuyPhut: truHuy ? Math.round(so(hanHuyGio) * 60) : null,
              maxAdvanceDays: so(maxAdvance),
              maxDailySessions: so(maxDaily),
              minSessionMinutes: so(minSession),
              sessionGapMinutes: so(gap),
              allowOtherCoach,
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
            <input id="ch-mo" type="number" min={0} max={1440} step={5} className="field xl:text-sm" value={mo} onChange={(e) => setMo(e.target.value)} />
          </FormField>
          <FormField label={t('lichPt.cauHinh.anHan')} htmlFor="ch-an" hint={t('lichPt.cauHinh.anHanGoiY')}>
            <input id="ch-an" type="number" min={0} max={240} step={5} className="field xl:text-sm" value={anHan} onChange={(e) => setAnHan(e.target.value)} />
          </FormField>
        </div>

        <div className="grid gap-3 sm:grid-cols-2">
          <FormField label={t('lichPt.cauHinh.maxAdvance')} htmlFor="ch-max-advance" hint={t('lichPt.cauHinh.maxAdvanceHint')}>
            <input id="ch-max-advance" type="number" min={1} max={365} className="field xl:text-sm" value={maxAdvance} onChange={(e) => setMaxAdvance(e.target.value)} />
          </FormField>
          <FormField label={t('lichPt.cauHinh.maxDaily')} htmlFor="ch-max-daily" hint={t('lichPt.cauHinh.maxDailyHint')}>
            <input id="ch-max-daily" type="number" min={1} max={20} className="field xl:text-sm" value={maxDaily} onChange={(e) => setMaxDaily(e.target.value)} />
          </FormField>
          <FormField label={t('lichPt.cauHinh.minSession')} htmlFor="ch-min-session" hint={t('lichPt.cauHinh.minSessionHint')}>
            <input id="ch-min-session" type="number" min={15} max={240} className="field xl:text-sm" value={minSession} onChange={(e) => setMinSession(e.target.value)} />
          </FormField>
          <FormField label={t('lichPt.cauHinh.gap')} htmlFor="ch-gap" hint={t('lichPt.cauHinh.gapHint')}>
            <input id="ch-gap" type="number" min={0} max={240} className="field xl:text-sm" value={gap} onChange={(e) => setGap(e.target.value)} />
          </FormField>
        </div>

        <label className="flex items-start gap-2 text-sm text-ink">
          <input type="checkbox" className="mt-0.5" checked={allowOtherCoach} onChange={(e) => setAllowOtherCoach(e.target.checked)} />
          <span>
            <span className="font-medium">{t('lichPt.cauHinh.allowOtherCoach')}</span>
            <span className="block text-xs text-muted">{t('lichPt.cauHinh.allowOtherCoachHint')}</span>
          </span>
        </label>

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
              className="field h-8 w-24 py-1 xl:text-sm"
              value={hanGio}
              disabled={theoGoi}
              onChange={(e) => setHanGio(e.target.value)}
            />
            {t('lichPt.cauHinh.gioTruocGioTap')}
          </label>
          <p className="text-xs text-muted">{t('lichPt.cauHinh.hanDoiLichGoiY')}</p>
        </fieldset>

        <fieldset className="space-y-2">
          <label className="flex items-start gap-2 text-sm text-ink">
            <input type="checkbox" className="mt-0.5" checked={truHuy} onChange={(e) => setTruHuy(e.target.checked)} />
            <span>
              <span className="font-medium">{t('lichPt.cauHinh.truHuyMuon')}</span>
              <span className="block text-xs text-muted">{t('lichPt.cauHinh.truHuyMuonGoiY')}</span>
            </span>
          </label>
          {truHuy ? (
            <label className="flex flex-wrap items-center gap-2 text-sm text-ink">
              {t('lichPt.cauHinh.huyMuonKhi')}
              <input
                type="number"
                min={0.5}
                max={168}
                step={0.5}
                aria-label={t('lichPt.cauHinh.soGioHuy')}
                className="field h-8 w-24 py-1 xl:text-sm max-xl:h-10"
                value={hanHuyGio}
                onChange={(e) => setHanHuyGio(e.target.value)}
              />
              {t('lichPt.cauHinh.gioTruocGioTap')}
            </label>
          ) : null}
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
      </VungNhap>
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

/** Training shows as "in progress" for at most 2 hours from the start (sổ lỗi #8). */
const TAP_TOI_DA_MS = 2 * 60 * 60_000;

/**
 * Status label key. A checked-in session past its end (capped at 2 hours from the start) reads
 * "not confirmed yet": the coach / front desk still has to mark it complete.
 */
export function nhanTrangThai(b: Pick<BuoiPt, 'trangThai' | 'batDau' | 'ketThuc'>, now = Date.now()): string {
  if (b.trangThai === 'checked_in') {
    const het = Math.min(new Date(b.ketThuc).getTime(), new Date(b.batDau).getTime() + TAP_TOI_DA_MS);
    if (now >= het) return 'lichPt.trangThai.chuaXacNhan';
  }
  return `lichPt.trangThai.${b.trangThai}`;
}

export function TrangThaiPill({ b }: { b: Pick<BuoiPt, 'trangThai' | 'laTapThu' | 'loaiBuoi' | 'batDau' | 'ketThuc'> }) {
  const t = useT();
  return (
    <Pill tone={TONE[b.trangThai]} className={cn('shrink-0 whitespace-nowrap', b.trangThai === 'cancelled' && 'opacity-60')}>
      {t(nhanTrangThai(b))}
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
  /** 31/10 — mở từ danh sách F0 / FA hội viên: chọn sẵn hội viên và loại buổi. */
  hoiVien?: HoiVienTapThu;
  loai?: LoaiBuoi;
}

type DoiTuongThu = 'hoi-vien' | 'lead';

/** Ô trạng thái suất F0 / FA của hội viên trong chu kỳ: chưa đặt / đã đặt (ngày) / đã tập. */
export function SuatThu({ nhan, b }: { nhan: string; b?: BuoiThuHoiVien }) {
  const t = useT();
  return (
    <span className={cn('inline-flex items-center gap-1 whitespace-nowrap text-xs', b ? 'text-ink' : 'text-warn')}>
      <span className="font-semibold">{nhan}</span>
      {b
        ? b.trangThai === 'completed'
          ? t('lichPt.tapThuHv.daTap')
          : t('lichPt.tapThuHv.daDat', { ngay: fmtDateTime(b.batDau) })
        : t('lichPt.tapThuHv.chuaDat')}
    </span>
  );
}

/** Khách đã chọn trong form đặt lịch; `tim` = chuỗi tìm lại mọi gói PT của khách. */
interface KhachPt {
  id: string;
  ten: string;
  phu?: string;
  tim: string;
}

const tenGoi = (g: GoiPt) => g.tenGoi ?? g.tenDichVu;
const cungGoi = (a: GoiPt, b: GoiPt) => a.entitlementId === b.entitlementId && a.participantId === b.participantId;

/** Gộp các dòng gói (mỗi dòng một quyền lợi PT × người tập) theo khách, giữ thứ tự backend trả. */
function nhomTheoKhach(ds: GoiPt[]): { khach: KhachPt; goi: GoiPt[] }[] {
  const m = new Map<string, { khach: KhachPt; goi: GoiPt[] }>();
  for (const g of ds) {
    const x = m.get(g.khachId);
    if (x) x.goi.push(g);
    else
      m.set(g.khachId, {
        khach: { id: g.khachId, ten: g.khachTen, phu: g.soDienThoai ?? g.maKhach, tim: g.maKhach ?? g.soDienThoai ?? g.khachTen },
        goi: [g],
      });
  }
  return [...m.values()];
}

/** Tên gói, mã gói, số buổi còn đặt được, hạn dùng — đủ để phân biệt các gói PT của một khách. */
function ThongTinGoi({ g, loai }: { g: GoiPt; loai: LoaiBuoi }) {
  const t = useT();
  return (
    <div className="min-w-0 text-sm">
      <div className="font-medium text-ink">{tenGoi(g)}</div>
      <div className="text-xs text-muted">
        {g.maGoi} · {g.khongGioiHan ? t('lichPt.khongGioiHan') : t('lichPt.conBuoi', { so: g.khaDung ?? 0 })}
        {g.buoiTang ? ` · ${t('lichPt.conBuoiTang', { so: g.buoiTangConLai ?? 0, tong: g.buoiTang })}` : ''}
        {g.hetHan ? ` · ${t('lichPt.dat.hetHan', { ngay: fmtDate(g.hetHan) })}` : ''}
      </div>
      {loai === 'tang' && !(g.buoiTangConLai ?? 0) ? <div className="text-xs text-bad">{t('lichPt.dat.hetBuoiTang')}</div> : null}
    </div>
  );
}

/**
 * Hộp thoại đặt buổi PT: buổi trong gói / buổi tặng (chọn gói PT của hội viên) hoặc tập thử F0 / FA.
 * 31/10 — F0 / FA đặt cho HỘI VIÊN (1 F0 + 1 FA mỗi chu kỳ 3 tháng, tự gắn lead nhu cầu PT) hoặc KHÁCH
 * TIỀM NĂNG (lead đang mở, một F0 rồi một FA).
 */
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
  /* SRS v2.2 — loại hình tập luyện: buổi trong gói / buổi tặng (hội viên có gói PT) hoặc tập thử F0 / FA. */
  const [loai, setLoai] = useState<LoaiBuoi>(macDinh.loai ?? (macDinh.hoiVien?.datDuoc ?? 'goi'));
  const laThu = loai === 'f0' || loai === 'fa';
  const [doiTuong, setDoiTuong] = useState<DoiTuongThu>('hoi-vien');
  /* Buổi trong gói / tặng: chọn khách trước, rồi gói để trừ buổi (khách một gói thì tự chọn). */
  const [khach, setKhach] = useState<KhachPt | null>(null);
  const goiQ = useGoiPt({ locationId, search: tim.trim() || undefined }, !macDinh.goi && !laThu && !khach);
  const goiKhachQ = useGoiPt({ locationId, search: khach?.tim }, !macDinh.goi && !laThu && Boolean(khach));
  const [goiChon, setGoiChon] = useState<GoiPt | undefined>();
  const [hlvChon, setHlvId] = useState(macDinh.hlvId ?? macDinh.goi?.hlvPhuTrachId ?? '');
  const [batDau, setBatDau] = useState(oGio(macDinh.batDau ?? gioGoiY()));
  const minSession = danhMuc?.cauHinh.minSessionMinutes ?? 15;
  const [durationChosen, setThoiLuong] = useState(60);
  const thoiLuong = Math.max(durationChosen, minSession);
  const durations = [...new Set([45, 60, 90, 120, minSession])].filter((p) => p >= minSession).sort((a, b) => a - b);
  const [ghiChu, setGhiChu] = useState('');
  const dat = useDatLichPt();
  const datThu = useDatTapThuPt();
  const [lead, setLead] = useState<{ id: string; ten: string; sdt?: string; locationId?: string } | null>(null);
  const [hoiVien, setHoiVien] = useState<HoiVienTapThu | undefined>(macDinh.hoiVien);
  const timTre = useDebouncedValue(tim.trim(), 300);
  const leadQ = useQuery({
    queryKey: ['lich-pt', 'lead-tap-thu', locationId, timTre],
    queryFn: () => leadApi.list({ page: 1, pageSize: 20, search: timTre || undefined, locationId }),
    enabled: laThu && doiTuong === 'lead' && !lead,
  });
  const hvQ = useHoiVienTapThu({ locationId, search: timTre || undefined }, laThu && doiTuong === 'hoi-vien' && !hoiVien);

  const datGoiDuoc = (g: GoiPt) => g.datDuoc && (loai !== 'tang' || (g.buoiTangConLai ?? 0) > 0);
  const dsKhach = nhomTheoKhach((goiQ.data ?? []).filter(datGoiDuoc));
  const dsGoiKhach = khach ? (goiKhachQ.data ?? []).filter((g) => g.khachId === khach.id && datGoiDuoc(g)) : [];
  /* Gói đã bấm chọn (còn hợp lệ với loại buổi đang chọn), không thì gói duy nhất của khách. */
  const goi =
    macDinh.goi ??
    (goiChon && dsGoiKhach.some((g) => cungGoi(g, goiChon)) ? goiChon : dsGoiKhach.length === 1 ? dsGoiKhach[0] : undefined);
  /* Chưa tự chọn HLV thì lấy PT phụ trách của gói. */
  const hlvId = hlvChon || goi?.hlvPhuTrachId || '';
  const dsLead = (leadQ.data?.items ?? []).filter((l) => l.stage !== 'won' && l.stage !== 'lost');
  const clbChon = laThu ? (doiTuong === 'hoi-vien' ? hoiVien?.locationId : lead?.locationId) ?? locationId : goi?.locationId;
  const hlv = danhMuc?.hlv.filter((h) => !clbChon || h.locationIds.includes(clbChon)) ?? [];
  const loi = laThu ? datThu.error : dat.error;
  /* Hội viên đã chọn mà loại buổi không còn suất (VD đã có F0 chu kỳ này mà chọn F0) → báo ngay. */
  const lechSuat = laThu && doiTuong === 'hoi-vien' && hoiVien ? hoiVien.datDuoc !== loai : false;
  const chonThu = laThu && (doiTuong === 'hoi-vien' ? Boolean(hoiVien) && !lechSuat : Boolean(lead));

  return (
    <HopThoai open onOpenChange={(o) => (!o ? onClose() : undefined)} title={t('lichPt.dat.tieuDe')} size="lg" focusODau>
      <VungNhap>
      <form
        className="space-y-3"
        onSubmit={(e) => {
          e.preventDefault();
          if (laThu) {
            if (!chonThu) return;
            datThu.mutate(
              {
                khachId: doiTuong === 'hoi-vien' ? hoiVien?.khachId : undefined,
                leadId: doiTuong === 'lead' ? lead?.id : hoiVien?.leadId,
                loai: loai === 'fa' ? 'fa' : 'f0',
                hlvId,
                batDau,
                thoiLuongPhut: thoiLuong,
                locationId: clbChon,
                ghiChu: ghiChu.trim() || undefined,
              },
              { onSuccess: onClose },
            );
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
              disabled={(Boolean(macDinh.goi) && (x === 'f0' || x === 'fa')) || (Boolean(macDinh.hoiVien) && (x === 'goi' || x === 'tang'))}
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
              <span className="block text-xs text-muted">{t(`lichPt.loaiBuoi.goiY.${x}`)}</span>
            </button>
          ))}
        </div>

        {laThu && !macDinh.hoiVien ? (
          <div className="inline-flex rounded-control border border-line p-0.5" role="radiogroup" aria-label={t('lichPt.tapThuHv.doiTuong')}>
            {(['hoi-vien', 'lead'] as const).map((x) => (
              <button
                key={x}
                type="button"
                role="radio"
                aria-checked={doiTuong === x}
                onClick={() => {
                  setDoiTuong(x);
                  setTim('');
                }}
                className={cn(
                  'rounded-control px-3 py-1 text-xs font-medium',
                  doiTuong === x ? 'bg-brand text-white' : 'text-muted hover:text-ink',
                )}
              >
                {t(`lichPt.tapThuHv.dt.${x}`)}
              </button>
            ))}
          </div>
        ) : null}

        {laThu && doiTuong === 'hoi-vien' ? (
          hoiVien ? (
            <div className="flex items-start justify-between gap-3 rounded-control border border-line bg-brand-tint px-3 py-2">
              <div className="min-w-0 space-y-0.5 text-sm">
                <div className="font-semibold text-ink">{hoiVien.khachTen}</div>
                <div className="text-xs text-muted">
                  {hoiVien.soDienThoai ?? hoiVien.maHoiVien ?? hoiVien.maKhach} ·{' '}
                  {t('lichPt.tapThuHv.chuKy', { so: hoiVien.chuKy, tu: fmtDate(hoiVien.chuKyTu), den: fmtDate(hoiVien.chuKyDen) })}
                </div>
                <div className="flex flex-wrap gap-3">
                  <SuatThu nhan="F0" b={hoiVien.f0} />
                  <SuatThu nhan="FA" b={hoiVien.fa} />
                </div>
                {lechSuat ? (
                  <div className="text-xs text-bad">
                    {hoiVien.datDuoc
                      ? t('lichPt.tapThuHv.lechSuat', { loai: hoiVien.datDuoc === 'fa' ? 'FA' : 'F0' })
                      : t('lichPt.tapThuHv.hetSuat', { ngay: fmtDate(hoiVien.chuKyDen) })}
                  </div>
                ) : null}
              </div>
              {!macDinh.hoiVien ? (
                <Button type="button" size="sm" variant="ghost" onClick={() => setHoiVien(undefined)}>
                  {t('lichPt.dat.doiGoi')}
                </Button>
              ) : null}
            </div>
          ) : (
            <FormField label={t('lichPt.tapThuHv.chonHoiVien')} htmlFor="pt-tim-hv" required>
              <input
                id="pt-tim-hv"
                className="field xl:text-sm"
                placeholder={t('lichPt.tapThuHv.timHoiVien')}
                value={tim}
                onChange={(e) => setTim(e.target.value)}
              />
              <div className="mt-1 max-h-56 overflow-y-auto rounded-control border border-line">
                {(hvQ.data ?? []).length === 0 ? (
                  <p className="p-3 text-sm text-muted">{hvQ.isLoading ? t('lichPt.dangTai') : t('lichPt.tapThuHv.khongCo')}</p>
                ) : (
                  (hvQ.data ?? []).map((h) => (
                    <button
                      key={h.khachId}
                      type="button"
                      onClick={() => {
                        setHoiVien(h);
                        if (h.datDuoc) setLoai(h.datDuoc);
                      }}
                      className="flex w-full items-center justify-between gap-2 border-b border-line px-3 py-2 text-left text-sm last:border-b-0 hover:bg-brand-tint"
                    >
                      <span className="min-w-0">
                        <span className="font-medium text-ink">{h.khachTen}</span>
                        <span className="ml-2 text-xs text-muted">{h.soDienThoai ?? h.maHoiVien ?? h.maKhach}</span>
                      </span>
                      <span className="flex shrink-0 gap-2">
                        <SuatThu nhan="F0" b={h.f0} />
                        <SuatThu nhan="FA" b={h.fa} />
                      </span>
                    </button>
                  ))
                )}
              </div>
            </FormField>
          )
        ) : laThu ? (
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
                className="field xl:text-sm"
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
                      onClick={() =>
                        setLead({
                          id: l.id,
                          ten: l.khachHang.hoTen,
                          sdt: l.khachHang.soDienThoai ?? undefined,
                          locationId: l.locationId ?? undefined,
                        })
                      }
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
        ) : macDinh.goi ? (
          <div className="rounded-control border border-line bg-brand-tint px-3 py-2">
            <div className="text-sm font-semibold text-ink">{macDinh.goi.khachTen}</div>
            <ThongTinGoi g={macDinh.goi} loai={loai} />
          </div>
        ) : khach ? (
          <div className="space-y-2 rounded-control border border-line bg-brand-tint px-3 py-2">
            <div className="flex items-start justify-between gap-3">
              <div className="min-w-0 text-sm">
                <div className="font-semibold text-ink">{khach.ten}</div>
                {khach.phu ? <div className="text-xs text-muted">{khach.phu}</div> : null}
              </div>
              <Button
                type="button"
                size="sm"
                variant="ghost"
                onClick={() => {
                  setKhach(null);
                  setGoiChon(undefined);
                }}
              >
                {t('lichPt.dat.doiKhach')}
              </Button>
            </div>
            {goiKhachQ.isLoading ? (
              <p className="text-sm text-muted">{t('lichPt.dangTai')}</p>
            ) : dsGoiKhach.length === 0 ? (
              <p className="text-sm text-bad">{t('lichPt.dat.khachHetGoi')}</p>
            ) : dsGoiKhach.length === 1 && goi ? (
              <ThongTinGoi g={goi} loai={loai} />
            ) : (
              <div className="space-y-1.5">
                <p className="text-xs font-medium text-ink">{t('lichPt.dat.chonGoiTru', { so: dsGoiKhach.length })}</p>
                <div className="space-y-1.5" role="radiogroup" aria-label={t('lichPt.dat.goiTru')}>
                  {dsGoiKhach.map((g) => {
                    const chon = Boolean(goi && cungGoi(g, goi));
                    return (
                      <button
                        key={`${g.entitlementId}-${g.participantId}`}
                        type="button"
                        role="radio"
                        aria-checked={chon}
                        onClick={() => setGoiChon(g)}
                        className={cn(
                          'block w-full rounded-control border bg-surface px-3 py-2 text-left',
                          chon ? 'border-brand ring-1 ring-brand' : 'border-line hover:border-brand/50',
                        )}
                      >
                        <ThongTinGoi g={g} loai={loai} />
                      </button>
                    );
                  })}
                </div>
              </div>
            )}
          </div>
        ) : (
          <FormField label={t('lichPt.dat.chonKhach')} htmlFor="pt-tim" required>
            <input
              id="pt-tim"
              className="field xl:text-sm"
              placeholder={t('lichPt.dat.timKhach')}
              value={tim}
              onChange={(e) => setTim(e.target.value)}
            />
            <div className="mt-1 max-h-56 overflow-y-auto rounded-control border border-line">
              {dsKhach.length === 0 ? (
                <p className="p-3 text-sm text-muted">{goiQ.isLoading ? t('lichPt.dangTai') : t('lichPt.dat.khongCoGoi')}</p>
              ) : (
                dsKhach.map(({ khach: k, goi: ds }) => (
                  <button
                    key={k.id}
                    type="button"
                    onClick={() => {
                      setKhach(k);
                      setGoiChon(undefined);
                    }}
                    className="flex w-full items-center justify-between gap-2 border-b border-line px-3 py-2 text-left text-sm last:border-b-0 hover:bg-brand-tint"
                  >
                    <span className="min-w-0">
                      <span className="font-medium text-ink">{k.ten}</span>
                      {k.phu ? <span className="ml-2 text-xs text-muted">{k.phu}</span> : null}
                      <span className="block truncate text-xs text-muted">{ds.map(tenGoi).join(' · ')}</span>
                    </span>
                    <span className="shrink-0 text-xs font-semibold tabular-nums text-brand-ink">
                      {ds.length > 1
                        ? t('lichPt.dat.soGoi', { so: ds.length })
                        : ds[0]?.khongGioiHan
                          ? '∞'
                          : t('lichPt.conBuoi', { so: ds[0]?.khaDung ?? 0 })}
                    </span>
                  </button>
                ))
              )}
            </div>
          </FormField>
        )}

        <div className="grid gap-3 sm:grid-cols-2">
          <FormField label={t('lichPt.hlv')} htmlFor="pt-hlv" required>
            <ChonMot
              id="pt-hlv"
              placeholder={t('lichPt.dat.chonHlv')}
              giaTri={hlvId}
              onChange={(v) => setHlvId(v ?? '')}
              muc={hlv.map((h) => ({
                giaTri: h.id,
                nhan: h.hoTen,
                phu: goi?.hlvPhuTrachId === h.id ? t('lichPt.phuTrach') : undefined,
              }))}
            />
          </FormField>
          <FormField label={t('lichPt.dat.batDau')} htmlFor="pt-bd" required>
            <NgayGioInput id="pt-bd" className="field xl:text-sm" value={batDau} onChange={(e) => setBatDau(e.target.value)} required />
          </FormField>
          <FormField label={t('lichPt.dat.thoiLuong')} htmlFor="pt-tl">
            <select id="pt-tl" className="field xl:text-sm" value={thoiLuong} onChange={(e) => setThoiLuong(Number(e.target.value))}>
              {durations.map((p) => (
                <option key={p} value={p}>
                  {t('lichPt.phut', { so: p })}
                </option>
              ))}
            </select>
          </FormField>
          <FormField label={t('lichPt.ghiChu')} htmlFor="pt-gc">
            <input id="pt-gc" className="field xl:text-sm" value={ghiChu} onChange={(e) => setGhiChu(e.target.value)} />
          </FormField>
        </div>

        {hlvId && (clbChon ?? locationId) ? (
          <CoachWeekGrid
            coachId={hlvId}
            locationId={clbChon ?? locationId}
            durationMinutes={thoiLuong}
            value={batDau}
            onPick={setBatDau}
          />
        ) : null}

        {loi ? <p className="text-sm text-bad">{loiCua(loi, t)}</p> : null}
        <div className="flex justify-end gap-2 pt-1">
          <Button type="button" variant="ghost" onClick={onClose}>
            {t('lichPt.dong')}
          </Button>
          <Button type="submit" disabled={(laThu ? !chonThu : !goi) || !hlvId || dat.isPending || datThu.isPending}>
            {t('lichPt.dat.xacNhan')}
          </Button>
        </div>
      </form>
      </VungNhap>
    </HopThoai>
  );
}

/* ───────────────────────── Ngăn chi tiết buổi ───────────────────────── */

export type FormBuoi = null | 'check-in' | 'doi-lich' | 'huy' | 'override' | 'hoan-thanh' | 'vang';

export function BuoiDrawer({
  b,
  danhMuc,
  formDau = null,
  onClose,
}: {
  b: BuoiPt | null;
  danhMuc?: DanhMucPt;
  /** Form opened right away, e.g. the quick Check-in button on the Today screen. */
  formDau?: FormBuoi;
  onClose: () => void;
}) {
  const t = useT();
  const [form, setForm] = useState<FormBuoi>(formDau);
  const [faceOpen, setFaceOpen] = useState(false);
  const [boId, setBoId] = useState<string | null>(b?.id ?? null);
  if ((b?.id ?? null) !== boId) {
    setBoId(b?.id ?? null);
    setForm(formDau);
  }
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
          {b.trangThai === 'completed' && !b.laTapThu ? (
            <>
              <dt className="text-muted">{t('lichPt.ratings.memberConfirm')}</dt>
              <dd className={b.customerConfirmedAt ? 'tabular-nums' : 'text-muted'}>
                {b.customerConfirmedAt ? fmtDateTime(b.customerConfirmedAt) : t('lichPt.ratings.notConfirmed')}
              </dd>
            </>
          ) : null}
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

        {b.laTapThu ? (
          <p className="rounded-control bg-pill-alt-bg px-3 py-2 text-sm text-pill-alt-fg">
            {[b.maThu, b.doiTuongThu ? t(`lichPt.tapThuHv.dt.${b.doiTuongThu}`) : null].filter(Boolean).join(' · ')}
            {b.maThu || b.doiTuongThu ? ' — ' : ''}
            {t('lichPt.laTapThuGoiY')}
          </p>
        ) : null}

        {b.thaoTac.length > 0 ? (
          <div className="flex flex-wrap gap-2">
            {co('xac-nhan') ? (
              <Button size="sm" disabled={xacNhan.isPending} onClick={() => xacNhan.mutate(b.id)}>
                <BadgeCheck className="h-3.5 w-3.5" aria-hidden />
                {t('lichPt.tt.xac-nhan')}
              </Button>
            ) : null}
            {co('check-in') ? (
              <Button size="sm" variant={form === 'check-in' ? 'subtle' : 'primary'} onClick={() => setForm('check-in')}>
                <UserCheck className="h-3.5 w-3.5" aria-hidden />
                {t('lichPt.tt.check-in')}
              </Button>
            ) : null}
            {co('check-in') ? (
              <Button size="sm" variant="subtle" onClick={() => setFaceOpen(true)}>
                <ScanFace className="h-3.5 w-3.5" aria-hidden />
                {t('lichPt.tt.check-in-face')}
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
        {xacNhan.error ? <p className="text-sm text-bad">{loiCua(xacNhan.error, t)}</p> : null}
        {b.trangThai === 'pending' ? <p className="text-xs text-muted">{t('lichPt.goiY.choXacNhan')}</p> : null}
        {/* Phản hồi 30/10: Hoàn thành chỉ mở khi buổi đã hết giờ — nói trước giờ mở để khỏi tưởng thiếu nút. */}
        {b.trangThai === 'checked_in' && !co('hoan-thanh') ? (
          <p className="text-xs text-muted">{t('lichPt.goiY.hoanThanhLuc', { gio: gio(b.ketThuc) })}</p>
        ) : null}

        {form === 'check-in' ? <CheckInForm b={b} onXong={() => setForm(null)} /> : null}
        {form === 'hoan-thanh' || form === 'vang' ? (
          <KetThucForm key={form} b={b} loai={form} onXong={() => setForm(null)} />
        ) : null}
        {form === 'doi-lich' ? <DoiLichForm b={b} danhMuc={danhMuc} onXong={() => setForm(null)} /> : null}
        {form === 'huy' ? <HuyForm b={b} onXong={() => setForm(null)} /> : null}
        {form === 'override' ? <OverrideForm b={b} onXong={() => setForm(null)} /> : null}
        {faceOpen ? <FaceCheckInDialog b={b} onClose={() => setFaceOpen(false)} /> : null}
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

/** Front desk confirms the customer is here (sổ lỗi #8): reason required, logged with the staff account. */
function CheckInForm({ b, onXong }: { b: BuoiPt; onXong: () => void }) {
  const t = useT();
  const [lyDo, setLyDo] = useState('');
  const checkIn = useCheckInPt();
  const du = lyDo.trim().length >= 5;
  return (
    <KhungForm tieuDe={t('lichPt.tt.check-in')}>
      <FormField
        label={t('lichPt.lyDoBatBuoc')}
        hint={t('lichPt.goiY.checkInTay')}
        error={checkIn.error instanceof ApiError ? checkIn.error.fieldError('lyDo') : undefined}
      >
        <input
          className="field text-sm"
          autoFocus
          value={lyDo}
          onChange={(e) => setLyDo(e.target.value)}
          onKeyDown={(e) => {
            if (e.key !== 'Enter' || e.nativeEvent.isComposing || e.keyCode === 229) return;
            e.preventDefault();
            if (du && !checkIn.isPending) checkIn.mutate({ id: b.id, lyDo: lyDo.trim() }, { onSuccess: onXong });
          }}
        />
      </FormField>
      {checkIn.error && !(checkIn.error instanceof ApiError && checkIn.error.fieldError('lyDo')) ? (
        <p className="text-sm text-bad">{loiCua(checkIn.error, t)}</p>
      ) : null}
      <div className="flex justify-end">
        <Button
          size="sm"
          disabled={checkIn.isPending || !du}
          onClick={() => checkIn.mutate({ id: b.id, lyDo: lyDo.trim() }, { onSuccess: onXong })}
        >
          {t('lichPt.xacNhan')}
        </Button>
      </div>
    </KhungForm>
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
      <input className="field xl:text-sm" placeholder={t('lichPt.ghiChu')} value={ghiChu} onChange={(e) => setGhiChu(e.target.value)} />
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
        <NgayGioInput aria-label={t('lichPt.dat.batDau')} className="field xl:text-sm" value={batDau} onChange={(e) => setBatDau(e.target.value)} />
        <ChonMot
          aria-label={t('lichPt.hlv')}
          giaTri={hlvId}
          onChange={(v) => setHlvId(v ?? '')}
          muc={hlv.map((h) => ({ giaTri: h.id, nhan: h.hoTen }))}
        />
      </div>
      <input className="field xl:text-sm" placeholder={t('lichPt.lyDoBatBuoc')} value={lyDo} onChange={(e) => setLyDo(e.target.value)} />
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
  const [ben, setBen] = useState('');
  const huy = useHuyPt();
  /* Chỉ buổi đã xác nhận (không phải tập thử) mới có thể bị trừ buổi khi huỷ muộn. */
  const hoiBen = b.trangThai === 'confirmed' && !b.leadId;
  return (
    <KhungForm tieuDe={t('lichPt.tt.huy')}>
      <p className="text-xs text-muted">{t('lichPt.goiY.huy')}</p>
      {hoiBen ? (
        <div className="space-y-1">
          <p className="text-sm font-medium text-ink">{t('lichPt.benHuy')}</p>
          <NhomChon
            aria-label={t('lichPt.benHuy')}
            value={ben}
            onChange={setBen}
            options={[
              { value: 'hoi-vien', label: t('lichPt.benHuyHoiVien') },
              { value: 'clb', label: t('lichPt.benHuyClb') },
            ]}
          />
        </div>
      ) : null}
      <input className="field xl:text-sm" placeholder={t('lichPt.lyDoBatBuoc')} value={lyDo} onChange={(e) => setLyDo(e.target.value)} />
      {huy.error ? <p className="text-sm text-bad">{loiCua(huy.error, t)}</p> : null}
      <div className="flex justify-end">
        <Button size="sm" variant="danger" disabled={huy.isPending || !lyDo.trim() || (hoiBen && !ben)} onClick={() => huy.mutate({ id: b.id, ghiChu: lyDo.trim(), clbHuy: ben === 'clb' }, { onSuccess: onXong })}>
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
        <select aria-label={t('lichPt.cot.trangThai')} className="field xl:text-sm" value={trangThai} onChange={(e) => setTrangThai(e.target.value as OverrideInput['trangThai'])}>
          {TT_OVERRIDE.map((s) => (
            <option key={s} value={s}>
              {t(`lichPt.trangThai.${s}`)}
            </option>
          ))}
        </select>
        <select aria-label={t('lichPt.override.buoi')} className="field xl:text-sm" value={buoi} onChange={(e) => setBuoi(e.target.value as OverrideInput['buoi'])}>
          {cachBuoi.map((c) => (
            <option key={c} value={c}>
              {t(`lichPt.override.${c}`)}
            </option>
          ))}
        </select>
      </div>
      <textarea className="field min-h-16 xl:text-sm" placeholder={t('lichPt.override.lyDo')} value={lyDo} onChange={(e) => setLyDo(e.target.value)} />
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
