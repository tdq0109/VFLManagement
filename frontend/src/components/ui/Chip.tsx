import { forwardRef, type ButtonHTMLAttributes } from 'react';
import type { LucideIcon } from 'lucide-react';
import { cn } from '@/lib/utils';

/* Chip bấm được — nút tròn nhỏ dạng nhãn (CHUAN_UI.md §3):
   - Gợi ý chọn nhanh / thao tác nhanh ("+1 ngày", "+7 ngày", "+ Ngày sinh"): bỏ trống `chon`.
   - Bật / tắt một lựa chọn trong nhóm chọn NHIỀU, hoặc chọn một trong danh sách dài, xuống dòng được
     (lý do, chuyên sâu, kết quả gọi): truyền `chon` → có `aria-pressed`.
   Chọn một trong ≤5 giá trị ngắn trên một hàng thì dùng <NhomChon>, không dùng Chip.

   `tone="bad"`: chip cảnh báo (còn thiếu, thao tác nguy hiểm, lý do mất khách). */

export interface ChipProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  /** Có giá trị → chip bật/tắt (aria-pressed). Bỏ trống → chip thao tác. */
  chon?: boolean;
  tone?: 'brand' | 'bad';
  icon?: LucideIcon;
}

const MAU = {
  brand: {
    bat: 'border-brand bg-brand-soft text-brand-ink',
    tat: 'border-line bg-surface text-ink hover:border-brand hover:text-brand-ink',
  },
  bad: {
    bat: 'border-bad bg-bad text-white',
    tat: 'border-bad/30 bg-pill-bad-bg text-pill-bad-fg hover:border-bad',
  },
} as const;

export const Chip = forwardRef<HTMLButtonElement, ChipProps>(function Chip(
  { chon, tone = 'brand', icon: Icon, className, type = 'button', children, ...props },
  ref,
) {
  return (
    <button
      ref={ref}
      type={type}
      aria-pressed={chon}
      className={cn(
        'inline-flex items-center gap-1 rounded-full border px-2.5 py-1 text-xs font-medium transition-colors',
        'disabled:pointer-events-none disabled:opacity-50 max-xl:min-h-9',
        chon ? MAU[tone].bat : MAU[tone].tat,
        className,
      )}
      {...props}
    >
      {Icon ? <Icon className="h-3.5 w-3.5" aria-hidden /> : null}
      {children}
    </button>
  );
});
