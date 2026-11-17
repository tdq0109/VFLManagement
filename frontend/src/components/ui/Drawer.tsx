'use client';

import type { ReactNode } from 'react';
import * as Dialog from '@radix-ui/react-dialog';
import { X } from 'lucide-react';
import { useT } from '@/components/shell/NgonNguProvider';
import { cn } from '@/lib/utils';
import { useKhungForm } from './khungForm';

/* Ngăn kéo trượt từ phải — dựng trên Radix Dialog nên đúng ARIA (focus trap,
   Esc, khoá cuộn nền) mà không phải tự viết. Dùng cho xem chi tiết và form
   thêm/sửa.

   Chứa form thì (CHUAN_UI.md §4):
   - `size` theo số ô: ≤8 ô "md" (mặc định), 9–15 ô "lg" + lưới 2 cột, >15 ô "xl" + chia nhóm;
   - `chuaLuu` để hỏi "Bỏ thay đổi?" khi đóng lúc đang sửa dở (xem useChuaLuu);
   - `focusODau` để mở ra là gõ được ngay. */

const RONG = {
  md: 'max-w-md',
  lg: 'max-w-2xl',
  xl: 'max-w-3xl',
} as const;

interface DrawerProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  title: ReactNode;
  description?: ReactNode;
  children: ReactNode;
  footer?: ReactNode;
  className?: string;
  /** Độ rộng. Mặc định md (448px). */
  size?: keyof typeof RONG;
  /** Đang có thay đổi chưa lưu: đóng thì hỏi trước. */
  chuaLuu?: boolean;
  /** Mở ra thì đặt con trỏ vào ô nhập đầu tiên (máy có chuột). */
  focusODau?: boolean;
}

export function Drawer({
  open,
  onOpenChange,
  title,
  description,
  children,
  footer,
  className,
  size = 'md',
  chuaLuu,
  focusODau,
}: DrawerProps) {
  const t = useT();
  const khung = useKhungForm({ open, onOpenChange, chuaLuu, focusODau });

  return (
    <Dialog.Root open={open} onOpenChange={khung.doiMo}>
      <Dialog.Portal>
        <Dialog.Overlay className="fixed inset-0 z-40 bg-ink/30" />
        <Dialog.Content
          onOpenAutoFocus={khung.khiMoTuFocus}
          onEscapeKeyDown={khung.khiEsc}
          className={cn(
            'fixed inset-y-0 right-0 z-50 flex w-full flex-col bg-surface shadow-menu focus:outline-none',
            RONG[size],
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
              className="rounded-control p-1 text-muted hover:bg-brand-tint hover:text-ink max-xl:p-2.5"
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
      {khung.hoiBoThayDoi}
    </Dialog.Root>
  );
}
