'use client';

import { useEffect, type RefObject } from 'react';

/* Lưu bị từ chối → đưa con trỏ tới ô lỗi ĐẦU TIÊN (quy tắc focus-management).
   FormField gắn aria-invalid lên ô có lỗi nên chỉ cần tìm ô đó. */

/** Đặt con trỏ vào ô lỗi đầu tiên trong vùng. Trả false nếu không có ô lỗi. */
export function focusLoiDau(vung: ParentNode | null | undefined = document): boolean {
  if (!vung) return false;
  const o =
    vung.querySelector<HTMLElement>('[aria-invalid="true"]:not([disabled])') ??
    vung.querySelector<HTMLElement>('[data-loi] :is(input, select, textarea, button):not([disabled])');
  if (!o) return false;
  o.focus();
  o.scrollIntoView?.({ block: 'center' });
  return true;
}

/**
 * Mỗi lần `loi` đổi sang một lỗi mới (khác null) thì đưa con trỏ tới ô lỗi đầu.
 *
 * ```tsx
 * useFocusLoiDau(formRef, luu.error);
 * ```
 */
export function useFocusLoiDau(ref: RefObject<HTMLElement | null>, loi: unknown): void {
  useEffect(() => {
    if (!loi) return;
    /* Đợi một khung hình để FormField kịp vẽ lỗi và gắn aria-invalid. */
    const id = requestAnimationFrame(() => focusLoiDau(ref.current));
    return () => cancelAnimationFrame(id);
  }, [ref, loi]);
}
