import { forwardRef, type ButtonHTMLAttributes } from 'react';
import { cn } from '@/lib/utils';

/* Ánh xạ từ bản cũ: `.btn-primary` → variant="primary", `.btn-ghost` →
   variant="ghost", `.btn-sm` → size="sm". Không dùng cva — thêm sau rẻ hơn gỡ.

   Mọi nút trong app dùng component này, không tự style `<button>` (CHUAN_UI.md §3).
   - Nút chỉ có icon: size="icon", BẮT BUỘC aria-label (kiểu TypeScript ép).
   - Nút dạng chữ liên kết (Xem tất cả, Bỏ lọc…): variant="link".
   - Nhóm nút chọn một (Tất cả / Sale / PT): dùng <NhomChon>, không ghép tay.

   Cỡ theo thiết bị mục tiêu: dưới 1280px (tablet ngang) nút cao ≥40px cho dễ
   chạm; từ 1280px giữ mật độ cũ cho chuột. */

type Variant = 'primary' | 'ghost' | 'danger' | 'subtle' | 'link';
type Size = 'sm' | 'md' | 'icon';

const base =
  'inline-flex select-none items-center justify-center gap-1.5 whitespace-nowrap ' +
  'rounded-control font-semibold transition-colors ' +
  'disabled:pointer-events-none disabled:opacity-50';

const VARIANT: Record<Variant, string> = {
  primary: 'bg-brand text-white hover:bg-brand-ink',
  ghost: 'border border-line bg-surface text-ink hover:bg-brand-soft',
  danger: 'bg-bad text-white hover:brightness-95',
  subtle: 'bg-brand-tint text-brand-ink hover:bg-brand-soft',
  link: 'text-brand underline-offset-2 hover:underline',
};

/* Cỡ máy tính là cỡ gốc; `max-xl:` chỉ nâng lên dưới 1280px. Viết theo chiều
   này để className="h-9" truyền vào vẫn thắng ở máy tính (tailwind-merge chỉ gỡ
   lớp cùng biến thể) — 17 nút bộ lọc đang đặt h-9 cho khớp ô nhập. */
const SIZE: Record<Size, string> = {
  sm: 'h-8 px-3 text-xs max-xl:h-10',
  md: 'h-10 px-4 text-sm max-xl:h-11',
  icon: 'h-8 w-8 shrink-0 p-0 max-xl:h-10 max-xl:w-10',
};

/* variant="link" không có khung nút: chỉ giữ vùng chạm đủ cao. */
const SIZE_LINK = 'min-h-8 px-1 text-sm max-xl:min-h-10';

type BaseProps = Omit<ButtonHTMLAttributes<HTMLButtonElement>, 'aria-label'> & {
  variant?: Variant;
};

/** Nút chỉ có icon phải có nhãn cho trình đọc màn hình và cho tooltip. */
type IconProps = BaseProps & { size: 'icon'; 'aria-label': string };
type TextProps = BaseProps & { size?: Exclude<Size, 'icon'>; 'aria-label'?: string };

export type ButtonProps = IconProps | TextProps;

export const Button = forwardRef<HTMLButtonElement, ButtonProps>(function Button(
  { className, variant = 'primary', size = 'md', type = 'button', ...props },
  ref,
) {
  return (
    <button
      ref={ref}
      type={type}
      className={cn(base, VARIANT[variant], variant === 'link' ? SIZE_LINK : SIZE[size], className)}
      {...props}
      /* Nút icon: chuột rê vào cũng thấy nhãn. */
      title={size === 'icon' ? (props.title ?? props['aria-label']) : props.title}
    />
  );
});
