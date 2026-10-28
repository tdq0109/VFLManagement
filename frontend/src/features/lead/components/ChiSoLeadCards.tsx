'use client';

import { CalendarClock, PhoneOff, TimerOff, UserX, X } from 'lucide-react';
import type { LucideIcon } from 'lucide-react';
import { useT } from '@/components/shell/NgonNguProvider';
import { cn } from '@/lib/utils';
import { LOC_NHANH } from '../flow';
import type { LocNhanh } from '../types';

/* "Cần xử lý" — các thẻ lọc nhanh kèm số đếm. Đây là hàng việc của sale mỗi
   sáng: hẹn hôm nay, gọi lại quá hạn, lead chưa ai nhận, lead chưa có số.

   Bộ lọc "lệch dữ liệu" vẫn tồn tại ở flow/backend nhưng KHÔNG còn là một thẻ
   ở đây: các thẻ chỉ hiện những mã có cấu hình trong `CAU_HINH`. */

type LocCoThe = Exclude<LocNhanh, 'lech-du-lieu'>;

const CAU_HINH: Record<LocCoThe, { icon: LucideIcon; tone: string; so: string }> = {
  'hen-hom-nay': { icon: CalendarClock, tone: 'text-info bg-pill-bg', so: 'text-info' },
  'qua-han': { icon: TimerOff, tone: 'text-bad bg-pill-bad-bg', so: 'text-bad' },
  'chua-giao-sale': { icon: UserX, tone: 'text-warn bg-pill-warn-bg', so: 'text-warn' },
  'chua-co-so': { icon: PhoneOff, tone: 'text-warn bg-pill-warn-bg', so: 'text-warn' },
};

const coThe = (k: LocNhanh): k is LocCoThe => k in CAU_HINH;

/* Số cột theo số thẻ: 4 thẻ thì 2×2 rồi một hàng 4, không để hàng 3 + 1 lẻ. */
const LUOI: Record<number, string> = {
  1: 'grid-cols-1',
  2: 'grid-cols-2',
  3: 'grid-cols-1 sm:grid-cols-3',
  4: 'grid-cols-2 lg:grid-cols-4',
};

interface Props {
  soLieu?: Record<LocNhanh, number>;
  active?: LocNhanh;
  onChon: (loc: LocNhanh | undefined) => void;
  /** Chỉ hiện các thẻ này (màn Việc của tôi bỏ "Chưa giao sale"). Mặc định: tất cả. */
  chiHien?: readonly LocNhanh[];
}

export function ChiSoLeadCards({ soLieu, active, onChon, chiHien = LOC_NHANH }: Props) {
  const t = useT();
  const the = chiHien.filter(coThe);
  return (
    <div className={cn('grid gap-2', LUOI[the.length] ?? 'grid-cols-2 lg:grid-cols-4')}>
      {the.map((k) => {
        const c = CAU_HINH[k];
        const Icon = c.icon;
        const so = soLieu?.[k] ?? 0;
        const dangChon = active === k;
        return (
          <button
            key={k}
            type="button"
            aria-pressed={dangChon}
            onClick={() => onChon(dangChon ? undefined : k)}
            className={cn(
              'flex items-center gap-2.5 rounded-card border bg-surface px-3 py-2 text-left transition-colors',
              dangChon ? 'border-brand ring-1 ring-brand' : 'border-line hover:border-brand/40',
              so === 0 && !dangChon && 'opacity-60',
            )}
          >
            <span className={cn('inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-control', c.tone)}>
              <Icon className="h-4 w-4" aria-hidden />
            </span>
            <span className="min-w-0 flex-1">
              <span className="block truncate text-xs font-semibold text-ink">{t(`lead.loc.${k}`)}</span>
              <span className="block truncate text-[11px] text-muted">{t(`lead.loc.${k}.goiY`)}</span>
            </span>
            <span className={cn('text-xl font-bold tabular-nums', so > 0 ? c.so : 'text-muted')}>{so}</span>
            {dangChon ? <X className="h-3.5 w-3.5 shrink-0 text-muted" aria-label={t('lead.boLoc.bo')} /> : null}
          </button>
        );
      })}
    </div>
  );
}
