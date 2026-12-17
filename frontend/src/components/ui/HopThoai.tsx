'use client';

import type { ReactNode } from 'react';
import * as Dialog from '@radix-ui/react-dialog';
import { X } from 'lucide-react';
import { useT } from '@/components/shell/NgonNguProvider';
import { cn } from '@/lib/utils';
import { useKhungForm } from './khungForm';

/* Hộp thoại giữa màn cho MỘT thao tác có form (đặt hẹn, ghi chăm sóc, sửa hồ
   sơ…). Khác ConfirmDialog (chỉ hỏi có/không) và Drawer (xem chi tiết): nội
   dung tự cuộn trong khung cao tối đa 90vh, màn hẹp thì bám đáy như bottom
   sheet. Mở được chồng lên Drawer — Radix tự lo focus trap và Esc.

   `chuaLuu` / `focusODau`: như Drawer (CHUAN_UI.md §4). */

const RONG = {
  md: 'sm:max-w-lg',
  lg: 'sm:max-w-2xl',
  xl: 'sm:max-w-3xl',
  /* Gần kín màn, cao cố định: cửa sổ làm việc dạng bảng tính (nhập Excel). Nội dung tự chia chỗ
     bằng `h-full flex flex-col` và tự cuộn trong bảng. */
  full: 'max-h-[100dvh] h-[100dvh] sm:h-[calc(100dvh-2rem)] sm:max-h-[calc(100dvh-2rem)] sm:max-w-[calc(100vw-2rem)]',
} as const;

interface HopThoaiProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  title: ReactNode;
  description?: ReactNode;
  children: ReactNode;
  /** Độ rộng trên màn lớn. Mặc định md. */
  size?: keyof typeof RONG;
  /** Đang có thay đổi chưa lưu: đóng thì hỏi trước. */
  chuaLuu?: boolean;
  /** Mở ra thì đặt con trỏ vào ô nhập đầu tiên (máy có chuột). */
  focusODau?: boolean;
}

export function HopThoai({
  open,
  onOpenChange,
  title,
  description,
  children,
  size = 'md',
  chuaLuu,
  focusODau,
}: HopThoaiProps) {
  const t = useT();
  const khung = useKhungForm({ open, onOpenChange, chuaLuu, focusODau });
  return (
    <Dialog.Root open={open} onOpenChange={khung.doiMo}>
      <Dialog.Portal>
        <Dialog.Overlay className="fixed inset-0 z-50 bg-ink/40" />
        <Dialog.Content
          onOpenAutoFocus={khung.khiMoTuFocus}
          onEscapeKeyDown={khung.khiEsc}
          className={cn(
            'fixed inset-x-0 bottom-0 z-50 flex max-h-[90dvh] w-full flex-col rounded-t-card bg-surface shadow-menu focus:outline-none',
            'sm:bottom-auto sm:left-1/2 sm:top-1/2 sm:-translate-x-1/2 sm:-translate-y-1/2 sm:rounded-card',
            RONG[size],
          )}
        >
          <div className="flex items-start justify-between gap-4 border-b border-line px-5 py-3.5">
            <div className="min-w-0">
              <Dialog.Title className="text-base font-bold text-ink">{title}</Dialog.Title>
              <Dialog.Description className={description ? 'mt-0.5 text-sm text-muted' : 'sr-only'}>
                {description ?? t('nen.xacNhanHanhDong')}
              </Dialog.Description>
            </div>
            <Dialog.Close
              aria-label={t('action.dong')}
              className="rounded-control p-1 text-muted hover:bg-brand-tint hover:text-ink max-xl:p-2.5"
            >
              <X className="h-4 w-4" />
            </Dialog.Close>
          </div>
          <div
            className={cn(
              'min-h-0 flex-1 px-5 py-4 max-sm:pb-[calc(1rem+env(safe-area-inset-bottom))]',
              size === 'full' ? 'overflow-hidden' : 'overflow-y-auto',
            )}
          >
            {children}
          </div>
        </Dialog.Content>
      </Dialog.Portal>
      {khung.hoiBoThayDoi}
    </Dialog.Root>
  );
}
