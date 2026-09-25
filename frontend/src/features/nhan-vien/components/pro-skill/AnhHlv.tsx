'use client';

import { initials } from '@/lib/format';
import { cn } from '@/lib/utils';

/* Ảnh đại diện HLV: ảnh theo đường link, không có thì chữ cái đầu. */
export function AnhHlv({ url, ten, className }: { url?: string; ten: string; className?: string }) {
  if (url) {
    return (
      // Ảnh từ đường link ngoài (chưa có kho ảnh) — không qua next/image để khỏi khai báo domain.
      // eslint-disable-next-line @next/next/no-img-element
      <img src={url} alt={ten} className={cn('shrink-0 rounded-full object-cover', className)} />
    );
  }
  return (
    <span
      aria-hidden
      className={cn('inline-flex shrink-0 items-center justify-center rounded-full bg-brand-soft font-bold text-brand-ink', className)}
    >
      {initials(ten)}
    </span>
  );
}
