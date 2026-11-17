'use client';

import { useRef, type ReactNode } from 'react';
import { useEnterChuyenO } from '@/lib/hooks/useEnterChuyenO';

/* Bọc một vùng chứa form để bật Enter chuyển ô (CHUAN_UI.md §4) khi không gắn
   được ref vào chính <form> — vd. nội dung hộp thoại thay theo thao tác, hay
   Drawer chi tiết có nhiều form nhỏ. Ô cuối / nút Lưu tính theo form chứa ô
   đang gõ, nên nhiều form trong cùng vùng không lẫn nhau. */
export function VungNhap({ children, className }: { children: ReactNode; className?: string }) {
  const ref = useRef<HTMLDivElement>(null);
  useEnterChuyenO(ref);
  return (
    <div ref={ref} className={className}>
      {children}
    </div>
  );
}
