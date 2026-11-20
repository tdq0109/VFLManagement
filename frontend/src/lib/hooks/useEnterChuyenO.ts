'use client';

import { useEffect, type RefObject } from 'react';
import { oNhapDau, xuLyEnter } from './enterChuyenO';

/**
 * Form hiện ra TRONG một khung đã mở sẵn (bấm "Sửa" trong Drawer chi tiết) thì `focusODau` của Drawer
 * không chạy lại — gọi hook này trong form để con trỏ vào ô nhập đầu ngay khi form hiện. Chỉ trên máy
 * có chuột (tablet không bật bàn phím ảo che nửa màn).
 */
export function useFocusODau(ref: RefObject<HTMLElement | null>): void {
  useEffect(() => {
    const vung = ref.current;
    if (!vung || !window.matchMedia('(pointer: fine)').matches) return;
    if (vung.contains(document.activeElement)) return;
    oNhapDau(vung)?.focus();
  }, [ref]);
}

/**
 * Bật "Enter chuyển ô" cho một form (hoặc một vùng chứa các ô).
 *
 * ```tsx
 * const formRef = useRef<HTMLFormElement>(null);
 * useEnterChuyenO(formRef);
 * <form ref={formRef} onSubmit={…}>…<Button type="submit">Lưu</Button></form>
 * ```
 *
 * Nút Lưu nằm ngoài form (chân Drawer) thì gắn `form="<id form>"` hoặc
 * `data-nut-luu` để Enter ở ô cuối tìm được nó. Ô tự dùng Enter thì gọi
 * `e.preventDefault()` hoặc gắn `data-enter="rieng"`. Quy tắc: enterChuyenO.ts.
 *
 * Không dùng cho form đăng nhập: ở đó Enter = gửi là điều người dùng chờ.
 */
export function useEnterChuyenO(ref: RefObject<HTMLElement | null>, bat = true): void {
  useEffect(() => {
    if (!bat) return;
    /* Nghe ở window (sau document) để mọi handler onKeyDown của React đã chạy
       xong và kịp preventDefault nếu chúng tự dùng Enter. */
    function nghe(e: KeyboardEvent) {
      const vung = ref.current;
      if (vung) xuLyEnter(e, vung);
    }
    window.addEventListener('keydown', nghe);
    return () => window.removeEventListener('keydown', nghe);
  }, [ref, bat]);
}
