'use client';

import type { ReactNode } from 'react';
import * as Dialog from '@radix-ui/react-dialog';
import { X } from 'lucide-react';
import { useT } from '@/components/shell/NgonNguProvider';
import { cn } from '@/lib/utils';
import { useKhungForm } from './khungForm';

/* Khung xem chi tiết / form thêm-sửa. Từ 10/11/2026 hiện thành hộp giữa màn
   (trước là ngăn trượt từ phải) — giữ tên Drawer để các chỗ dùng không phải
   đổi. Dựng trên Radix Dialog nên đúng ARIA (focus trap, Esc, khoá cuộn nền).
   - Cao tối đa 90dvh: tiêu đề và footer đứng yên, thân tự cuộn.
   - Màn hẹp: bám đáy như bottom sheet, giống HopThoai; chân chừa vùng thanh vuốt của điện thoại.
   - `phia="trai"`: ngăn kéo cao hết màn từ cạnh trái — chỉ cho menu của AppShell.
   - HopThoai / ConfirmDialog mở chồng lên vẫn nằm trên (cùng z-50, portal
     sau thì đè lên).

   Chứa form thì (CHUAN_UI.md §4):
   - `size` theo số ô: ≤8 ô "md" (mặc định), 9–15 ô "lg" + lưới 2 cột, >15 ô "xl" + chia nhóm;
     `className` của màn (max-w-…) vẫn đè được `size` nhờ tailwind-merge;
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
  /** "trai": ngăn kéo cao hết màn trượt từ cạnh trái (menu điện thoại). Mặc định hộp giữa màn / sheet đáy. */
  phia?: 'giua' | 'trai';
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
  phia = 'giua',
}: DrawerProps) {
  const t = useT();
  const khung = useKhungForm({ open, onOpenChange, chuaLuu, focusODau });

  return (
    <Dialog.Root open={open} onOpenChange={khung.doiMo}>
      <Dialog.Portal>
        <Dialog.Overlay className="fixed inset-0 z-40 bg-ink/40" />
        <Dialog.Content
          onOpenAutoFocus={khung.khiMoTuFocus}
          onEscapeKeyDown={khung.khiEsc}
          className={cn(
            phia === 'trai'
              ? 'fixed inset-y-0 left-0 z-50 flex h-dvh w-[85vw] max-w-xs flex-col bg-surface pb-[env(safe-area-inset-bottom)] pt-[env(safe-area-inset-top)] shadow-menu focus:outline-none'
              : cn(
                  'fixed inset-x-0 bottom-0 z-50 mx-auto flex max-h-[90dvh] w-full flex-col rounded-t-card bg-surface shadow-menu focus:outline-none',
                  'sm:bottom-auto sm:left-1/2 sm:right-auto sm:mx-0 sm:top-1/2 sm:w-[calc(100vw-2rem)] sm:-translate-x-1/2 sm:-translate-y-1/2 sm:rounded-card',
                  RONG[size],
                ),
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
              className="shrink-0 rounded-control p-1 text-muted hover:bg-brand-tint hover:text-ink max-xl:p-2.5"
            >
              <X className="h-4 w-4" />
            </Dialog.Close>
          </div>

          <div className={cn('min-h-0 flex-1 overflow-auto px-5 py-4', !footer && 'max-sm:pb-[calc(1rem+env(safe-area-inset-bottom))]')}>
            {children}
          </div>

          {footer ? (
            <div className="flex justify-end gap-2 border-t border-line px-5 py-3 max-sm:pb-[calc(0.75rem+env(safe-area-inset-bottom))]">
              {footer}
            </div>
          ) : null}
        </Dialog.Content>
      </Dialog.Portal>
      {khung.hoiBoThayDoi}
    </Dialog.Root>
  );
}
