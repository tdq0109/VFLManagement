'use client';

import type { LucideIcon } from 'lucide-react';
import { cn } from '@/lib/utils';

/* Thanh chọn mục dạng "segmented" — dùng cho mục con trong từng khu của màn
   Nhân sự (Chờ duyệt / Đơn nghỉ / Đăng ký…, BHXH / Lương cơ bản…). Có số đếm
   tuỳ chọn; `nhan` là chữ đã dịch. */

export interface MucThanh<K extends string> {
  id: K;
  nhan: string;
  icon?: LucideIcon;
  dem?: number;
  /** Số đếm cần chú ý (tô đỏ). */
  canChuY?: boolean;
}

interface Props<K extends string> {
  muc: readonly MucThanh<K>[];
  chon: K;
  onChon: (id: K) => void;
  ariaLabel: string;
  className?: string;
}

export function ThanhMuc<K extends string>({ muc, chon, onChon, ariaLabel, className }: Props<K>) {
  return (
    <div
      role="tablist"
      aria-label={ariaLabel}
      className={cn('inline-flex max-w-full flex-wrap gap-1 rounded-control bg-bg p-1', className)}
    >
      {muc.map((m) => {
        const Icon = m.icon;
        const dang = m.id === chon;
        return (
          <button
            key={m.id}
            type="button"
            role="tab"
            aria-selected={dang}
            onClick={() => onChon(m.id)}
            className={cn(
              'inline-flex items-center gap-1.5 rounded-[6px] px-3 py-1.5 text-sm font-semibold transition-colors',
              dang ? 'bg-surface text-brand-ink shadow-card' : 'text-muted hover:text-ink',
            )}
          >
            {Icon ? <Icon className="h-4 w-4" aria-hidden /> : null}
            {m.nhan}
            {m.dem !== undefined && m.dem > 0 ? (
              <span
                className={cn(
                  'rounded-full px-1.5 text-[11px] font-bold tabular-nums',
                  m.canChuY ? 'bg-bad text-white' : 'bg-line text-ink',
                )}
              >
                {m.dem}
              </span>
            ) : null}
          </button>
        );
      })}
    </div>
  );
}
