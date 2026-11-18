'use client';

import type { ReactNode } from 'react';
import * as Dialog from '@radix-ui/react-dialog';
import { X } from 'lucide-react';
import { useT } from '@/components/shell/NgonNguProvider';
import { cn } from '@/lib/utils';

/* Khung xem chi tiết / form thêm-sửa. Từ 10/11/2026 hiện thành hộp giữa màn
   (trước là ngăn trượt từ phải) — giữ tên Drawer để 27 chỗ dùng không phải
   đổi. Dựng trên Radix Dialog nên đúng ARIA (focus trap, Esc, khoá cuộn nền).
   - Cao tối đa 90vh: tiêu đề và footer đứng yên, thân tự cuộn.
   - `className` của màn chỉ nên là độ rộng (max-w-xl … max-w-5xl); mặc định
     max-w-lg. tailwind-merge để class của màn đè mặc định.
   - Màn hẹp: bám đáy như bottom sheet, giống HopThoai.
   - HopThoai / ConfirmDialog mở chồng lên vẫn nằm trên (cùng z-50, portal
     sau thì đè lên). */

interface DrawerProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  title: ReactNode;
  description?: ReactNode;
  children: ReactNode;
  footer?: ReactNode;
  className?: string;
}

export function Drawer({
  open,
  onOpenChange,
  title,
  description,
  children,
  footer,
  className,
}: DrawerProps) {
  const t = useT();

  return (
    <Dialog.Root open={open} onOpenChange={onOpenChange}>
      <Dialog.Portal>
        <Dialog.Overlay className="fixed inset-0 z-40 bg-ink/40" />
        <Dialog.Content
          className={cn(
            'fixed inset-x-0 bottom-0 z-50 mx-auto flex max-h-[90vh] w-full max-w-lg flex-col rounded-t-card bg-surface shadow-menu focus:outline-none',
            'sm:bottom-auto sm:left-1/2 sm:right-auto sm:mx-0 sm:top-1/2 sm:w-[calc(100vw-2rem)] sm:-translate-x-1/2 sm:-translate-y-1/2 sm:rounded-card',
            className,
          )}
        >
          <div className="flex items-start justify-between gap-4 border-b border-line px-5 py-4">
            <div className="min-w-0">
              <Dialog.Title className="text-base font-bold text-ink">{title}</Dialog.Title>
              <Dialog.Description
                className={description ? 'mt-0.5 text-sm text-muted' : 'sr-only'}
              >
                {description ?? t('nen.bangThongTin')}
              </Dialog.Description>
            </div>
            <Dialog.Close
              aria-label={t('action.dong')}
              className="shrink-0 rounded-control p-1 text-muted hover:bg-brand-tint hover:text-ink"
            >
              <X className="h-4 w-4" />
            </Dialog.Close>
          </div>

          <div className="min-h-0 flex-1 overflow-auto px-5 py-4">{children}</div>

          {footer ? (
            <div className="flex justify-end gap-2 border-t border-line px-5 py-3">{footer}</div>
          ) : null}
        </Dialog.Content>
      </Dialog.Portal>
    </Dialog.Root>
  );
}
