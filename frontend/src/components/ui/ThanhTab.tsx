'use client';

import type { LucideIcon } from 'lucide-react';
import type { ReactNode } from 'react';
import { cn } from '@/lib/utils';

/* Thanh tab gạch dưới cho các PHẦN của một màn / một hồ sơ (CHUAN_UI.md §3). Đúng mẫu WAI-ARIA:
   role="tablist" + role="tab" + aria-selected — trình đọc màn hình biết đang ở tab nào.

   - Chọn giá trị (lọc) thì dùng <NhomChon>, không dùng ThanhTab.
   - Nội dung tab đặt ngay dưới, bọc role="tabpanel" nếu cần.
   - Muốn F5 / gửi đường dẫn giữ tab: màn tự đưa `value` lên URL (vd. ?tab=). */

export interface MucTab<T extends string> {
  id: T;
  label: ReactNode;
  icon?: LucideIcon;
  /** Số đếm nhỏ cạnh nhãn (vd. đơn chờ duyệt). 0 / undefined thì ẩn. */
  dem?: number;
}

interface ThanhTabProps<T extends string> {
  items: readonly MucTab<T>[];
  value: T;
  onChange: (id: T) => void;
  'aria-label': string;
  className?: string;
}

export function ThanhTab<T extends string>({ items, value, onChange, 'aria-label': nhan, className }: ThanhTabProps<T>) {
  return (
    <div role="tablist" aria-label={nhan} className={cn('flex gap-1 overflow-x-auto border-b border-line', className)}>
      {items.map((m) => {
        const chon = m.id === value;
        return (
          <button
            key={m.id}
            type="button"
            role="tab"
            aria-selected={chon}
            onClick={() => onChange(m.id)}
            className={cn(
              '-mb-px inline-flex shrink-0 items-center gap-2 border-b-2 px-3 py-2.5 text-sm transition-colors max-xl:min-h-10',
              chon ? 'border-brand font-semibold text-brand-ink' : 'border-transparent text-muted hover:text-ink',
            )}
          >
            {m.icon ? <m.icon className="h-4 w-4" aria-hidden /> : null}
            {m.label}
            {m.dem ? (
              <span className="rounded-full bg-bad px-1.5 text-2xs font-bold tabular-nums text-white">{m.dem}</span>
            ) : null}
          </button>
        );
      })}
    </div>
  );
}
