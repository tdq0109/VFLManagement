'use client';

import type { LucideIcon } from 'lucide-react';
import { cn } from '@/lib/utils';

/* Nhóm nút chọn MỘT trong vài giá trị ngắn, hiện cùng lúc (Tất cả / Sale / PT,
   Tuần / Ngày, Bảng / Thẻ). Thay cho các cụm <button aria-pressed> ghép tay ở
   từng màn (CHUAN_UI.md §3).

   - ≤5 lựa chọn và nhãn ngắn. Nhiều hơn hoặc nhãn dài → <select> / combobox.
   - Không dùng làm tab chuyển màn (đó là điều hướng, dùng Link).
   - Cỡ theo thiết bị mục tiêu: dưới 1280px mỗi nút cao ≥36px trong khung 40px. */

export interface LuaChonNhom<T extends string> {
  value: T;
  label: string;
  /** Icon đứng trước nhãn (tuỳ chọn). */
  icon?: LucideIcon;
}

interface NhomChonProps<T extends string> {
  value: T;
  onChange: (value: T) => void;
  options: readonly LuaChonNhom<T>[];
  /** Nhãn cả nhóm cho trình đọc màn hình, vd. "Vai trò". */
  'aria-label': string;
  disabled?: boolean;
  className?: string;
}

export function NhomChon<T extends string>({
  value,
  onChange,
  options,
  'aria-label': nhan,
  disabled,
  className,
}: NhomChonProps<T>) {
  return (
    <div
      role="group"
      aria-label={nhan}
      className={cn('inline-flex rounded-control border border-line bg-surface p-0.5', className)}
    >
      {options.map((o) => {
        const chon = o.value === value;
        return (
          <button
            key={o.value}
            type="button"
            aria-pressed={chon}
            disabled={disabled}
            onClick={() => onChange(o.value)}
            className={cn(
              'inline-flex items-center gap-1.5 rounded-[8px] px-2.5 py-1 text-xs font-semibold transition-colors max-xl:min-h-9',
              'disabled:pointer-events-none disabled:opacity-50',
              chon ? 'bg-brand text-white' : 'text-muted hover:text-ink',
            )}
          >
            {o.icon ? <o.icon className="h-3.5 w-3.5" aria-hidden /> : null}
            {o.label}
          </button>
        );
      })}
    </div>
  );
}
