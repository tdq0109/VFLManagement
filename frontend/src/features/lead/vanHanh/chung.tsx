'use client';

import type { ReactNode } from 'react';
import Link from 'next/link';
import { usePathname } from 'next/navigation';
import { AlarmClock, CalendarDays, ConciergeBell, Dumbbell, UserCheck, XCircle } from 'lucide-react';
import type { LucideIcon } from 'lucide-react';
import { Button, Pill, type PillProps } from '@/components/ui';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { cn } from '@/lib/utils';
import { useGhiNhanDen, useKetQuaTapThu } from '../hooks/useLeadMutations';
import type { KetQuaTapThu } from '../types';
import { useBangSla } from './hooks';
import { LOAI_SLA, type MucLich } from './types';

/* Mảnh dùng chung của bốn màn vận hành CRM: thanh chuyển màn, nhãn trạng thái, giờ,
   và các nút thao tác nhanh (khách đến, kết quả tập thử). */

/* Một mục menu "Vận hành CRM" (/lead/van-hanh), bốn tab bên trong — xếp theo thứ tự việc
   trong ngày: xem lịch → đón khách → theo dõi tập thử → rà cảnh báo SLA. */
export const VAN_HANH_GOC = '/lead/van-hanh';

export const MAN_VAN_HANH: readonly { href: string; khoa: string; icon: LucideIcon }[] = [
  { href: `${VAN_HANH_GOC}/lich-hen`, khoa: 'vanHanh.nav.lichHen', icon: CalendarDays },
  { href: `${VAN_HANH_GOC}/le-tan`, khoa: 'vanHanh.nav.leTan', icon: ConciergeBell },
  { href: `${VAN_HANH_GOC}/tap-thu`, khoa: 'vanHanh.nav.tapThu', icon: Dumbbell },
  { href: `${VAN_HANH_GOC}/sla`, khoa: 'vanHanh.nav.sla', icon: AlarmClock },
];

/** Tiêu đề + thanh tab giữa bốn màn vận hành (cùng một mục menu). */
export function VanHanhDau({ tieuDe, moTa, phai }: { tieuDe: string; moTa?: string; phai?: ReactNode }) {
  const t = useT();
  const pathname = usePathname();
  /* Số vi phạm SLA hiện ngay trên tab, để đứng ở tab nào cũng thấy còn bao nhiêu lead trễ.
     Cùng khoá truy vấn với màn SLA nên không gọi thêm lần nào khi mở tab đó. */
  const { current: scope } = useLocationScope();
  const sla = useBangSla({ locationId: scope === ALL_LOCATIONS ? undefined : scope });
  const soSla = sla.data ? LOAI_SLA.reduce((a, k) => a + (sla.data.demTheoLoai[k] ?? 0), 0) : 0;
  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div className="min-w-0">
          <h1 className="text-2xl font-bold text-ink">{tieuDe}</h1>
          {moTa ? <p className="mt-0.5 text-sm text-muted">{moTa}</p> : null}
        </div>
        {phai ? <div className="flex flex-wrap items-center gap-2">{phai}</div> : null}
      </div>
      <nav aria-label={t('vanHanh.nav.nhan')} className="flex gap-1 overflow-x-auto border-b border-line">
        {MAN_VAN_HANH.map(({ href, khoa, icon: Icon }) => {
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
              {href.endsWith('/sla') && soSla > 0 ? (
                <span className="ml-0.5 rounded-full bg-pill-bad-bg px-1.5 text-xs font-semibold tabular-nums text-pill-bad-fg">
                  {soSla}
                </span>
              ) : null}
            </Link>
          );
        })}
      </nav>
    </div>
  );
}

const pad2 = (n: number) => String(n).padStart(2, '0');

/** "08:30" theo giờ máy. */
export function gio(iso: string): string {
  const d = new Date(iso);
  return `${pad2(d.getHours())}:${pad2(d.getMinutes())}`;
}

/** "Quá 40 phút" / "Quá 3 giờ 10 phút" / "Quá 2 ngày". */
export function khoangPhut(phut: number, t: (k: string, p?: Record<string, string | number>) => string): string {
  if (phut < 60) return t('vanHanh.phut', { so: phut });
  if (phut < 24 * 60) {
    const g = Math.floor(phut / 60);
    const p = phut % 60;
    return p === 0 ? t('vanHanh.gio', { so: g }) : t('vanHanh.gioPhut', { gio: g, phut: p });
  }
  return t('vanHanh.ngay', { so: Math.floor(phut / (24 * 60)) });
}

const TONE: Record<string, PillProps['tone']> = {
  scheduled: 'default',
  booked: 'default',
  arrived: 'ok',
  checked_in: 'ok',
  completed: 'ok',
  no_show: 'bad',
  cancelled: 'warn',
  rescheduled: 'warn',
};

/** Trạng thái lịch hẹn / buổi tập thử. Khoá i18n dùng lại của màn chi tiết lead. */
export function TrangThaiMuc({ muc }: { muc: Pick<MucLich, 'loai' | 'trangThai'> }) {
  const t = useT();
  const khoa = muc.loai === 'hen' ? `lead.lichHen.${muc.trangThai}` : `lead.tapThu.${muc.trangThai}`;
  return (
    <Pill tone={TONE[muc.trangThai] ?? 'default'} className="shrink-0 whitespace-nowrap">
      {t(khoa)}
    </Pill>
  );
}

/** Nhãn loại: Hẹn tư vấn / Tập thử Club / Tập thử PT. */
export function LoaiMuc({ muc, gon = false }: { muc: Pick<MucLich, 'loai' | 'loaiTapThu' | 'buoiSo'>; gon?: boolean }) {
  const t = useT();
  if (muc.loai === 'hen') {
    return <span className="inline-flex items-center gap-1 whitespace-nowrap text-xs font-medium text-brand-ink">{t('vanHanh.loai.hen')}</span>;
  }
  return (
    <span className="inline-flex items-center gap-1 whitespace-nowrap text-xs font-medium text-warn">
      {t(muc.loaiTapThu === 'pt' ? 'vanHanh.loai.tapThuPt' : 'vanHanh.loai.tapThuClub')}
      {!gon && muc.buoiSo ? <span className="text-muted">· {t('vanHanh.buoiSo', { so: muc.buoiSo })}</span> : null}
    </span>
  );
}

/** Màu vạch bên trái của thẻ trên lịch. */
export function mauMuc(muc: Pick<MucLich, 'loai' | 'trangThai'>): string {
  if (muc.trangThai === 'no_show') return 'border-l-bad';
  if (muc.trangThai === 'cancelled' || muc.trangThai === 'rescheduled') return 'border-l-line';
  if (muc.trangThai === 'arrived' || muc.trangThai === 'completed' || muc.trangThai === 'checked_in') return 'border-l-ok';
  return muc.loai === 'hen' ? 'border-l-brand' : 'border-l-warn';
}

/**
 * Nút thao tác nhanh trên một mục lịch:
 *  - lịch hẹn còn chờ → "Khách đến" (POST /lead/{id}/den-clb, giờ đến = bây giờ, CLB của lịch hẹn)
 *  - buổi tập thử còn chờ → "Đã tập" (kèm kết quả) / "Vắng"
 * Thao tác phức tạp hơn (đổi hẹn, chọn sale/HLV) mở chi tiết lead.
 */
export function ThaoTacNhanh({ muc, onMoLead }: { muc: MucLich; onMoLead: (leadId: string) => void }) {
  const t = useT();
  const den = useGhiNhanDen();
  const ketQua = useKetQuaTapThu();

  if (muc.loai === 'hen') {
    if (!muc.denDuoc) {
      return (
        <Button size="sm" variant="ghost" onClick={() => onMoLead(muc.leadId)}>
          {t('vanHanh.moLead')}
        </Button>
      );
    }
    return (
      <Button
        size="sm"
        disabled={den.isPending}
        onClick={() =>
          den.mutate({
            id: muc.leadId,
            input: { denLuc: new Date().toISOString(), locationId: muc.locationId },
          })
        }
      >
        <UserCheck className="h-3.5 w-3.5" aria-hidden />
        {t('vanHanh.khachDen')}
      </Button>
    );
  }

  if (!muc.choKetQua) {
    return (
      <Button size="sm" variant="ghost" onClick={() => onMoLead(muc.leadId)}>
        {t('vanHanh.moLead')}
      </Button>
    );
  }

  function ghi(trangThai: 'completed' | 'no_show', kq?: KetQuaTapThu) {
    ketQua.mutate({ id: muc.leadId, tapThuId: muc.id, input: { trangThai, ketQua: kq } });
  }

  return (
    <div className="flex items-center justify-end gap-1">
      <select
        aria-label={t('vanHanh.ketQuaTapThu')}
        className="field h-8 w-auto py-1 text-xs"
        disabled={ketQua.isPending}
        value=""
        onChange={(e) => {
          if (e.target.value) ghi('completed', e.target.value as KetQuaTapThu);
        }}
      >
        <option value="">{t('vanHanh.daTap')}</option>
        {(['hai-long', 'can-nhac', 'khong-phu-hop'] as const).map((k) => (
          <option key={k} value={k}>
            {t(`lead.ketQuaTapThu.${k}`)}
          </option>
        ))}
      </select>
      <Button size="sm" variant="ghost" disabled={ketQua.isPending} onClick={() => ghi('no_show')}>
        <XCircle className="h-3.5 w-3.5" aria-hidden />
        {t('vanHanh.vang')}
      </Button>
    </div>
  );
}

/** Ô đếm có thể bấm để lọc. */
export function TheDem({
  nhan,
  so,
  chon,
  tone = 'default',
  goiY,
  onClick,
}: {
  nhan: string;
  so: number | undefined;
  chon?: boolean;
  tone?: 'default' | 'warn' | 'bad' | 'ok';
  goiY?: string;
  onClick?: () => void;
}) {
  const mau = tone === 'bad' ? 'text-bad' : tone === 'warn' ? 'text-warn' : tone === 'ok' ? 'text-ok' : 'text-ink';
  return (
    <button
      type="button"
      onClick={onClick}
      aria-pressed={chon}
      className={cn(
        'flex flex-col gap-0.5 rounded-card border bg-surface px-3 py-2.5 text-left transition-colors',
        chon ? 'border-brand ring-1 ring-brand' : 'border-line hover:border-brand/40',
      )}
    >
      <span className={cn('text-xl font-bold tabular-nums', so ? mau : 'text-muted')}>{so ?? '…'}</span>
      <span className="truncate text-sm font-semibold text-ink">{nhan}</span>
      {goiY ? <span className="line-clamp-2 text-xs text-muted">{goiY}</span> : null}
    </button>
  );
}

