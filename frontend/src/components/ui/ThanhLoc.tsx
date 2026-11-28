'use client';

import { useId, useState, type ReactNode } from 'react';
import { SlidersHorizontal } from 'lucide-react';
import { useT } from '@/components/shell/NgonNguProvider';
import { cn } from '@/lib/utils';
import { Button } from './Button';

/* Hàng tìm + lọc phía trên danh sách (CHUAN_UI.md §5).

   - Máy tính / tablet: mọi ô nằm trên một hàng tự xuống dòng — như các màn vẫn dựng tay.
   - Điện thoại (<768px): chỉ còn ô tìm (giãn hết chiều ngang) + nút "Bộ lọc (n)"; bấm nút thì
     các ô lọc hiện thành cột, mỗi ô rộng hết dòng. Danh sách không bị chục ô lọc đẩy khỏi màn đầu.

   `tim`: ô tìm, luôn hiện. `children`: các ô lọc còn lại. `cuoi`: thứ luôn hiện ở cuối hàng
   (Xoá lọc, số kết quả…). `soDangLoc`: số bộ lọc đang bật (không tính ô tìm) — hiện trên nút. */

interface ThanhLocProps {
  tim?: ReactNode;
  children?: ReactNode;
  cuoi?: ReactNode;
  soDangLoc?: number;
  className?: string;
}

export function ThanhLoc({ tim, children, cuoi, soDangLoc = 0, className }: ThanhLocProps) {
  const t = useT();
  const [mo, setMo] = useState(false);
  const id = useId();

  return (
    <div className={cn('flex flex-wrap items-center gap-2', className)}>
      {tim ? (
        /* `contents` trên màn lớn: ô tìm là con trực tiếp của hàng như khi màn tự dựng (giữ flex-… của nó). */
        <div className="contents max-md:block max-md:min-w-0 max-md:flex-1 max-md:[&>*]:w-full max-md:[&>*]:min-w-0 max-md:[&_.field]:w-full max-md:[&_.field]:min-w-0">
          {tim}
        </div>
      ) : null}
      {children ? (
        <>
          <Button
            variant="ghost"
            className={cn('md:hidden', !tim && 'flex-1')}
            aria-expanded={mo}
            aria-controls={id}
            onClick={() => setMo((v) => !v)}
          >
            <SlidersHorizontal className="h-4 w-4" aria-hidden />
            {soDangLoc > 0 ? t('nen.boLocSo', { so: soDangLoc }) : t('nen.boLoc')}
          </Button>
          <div
            id={id}
            className={cn(
              'contents max-md:w-full max-md:flex-col max-md:items-stretch max-md:gap-2',
              'max-md:[&>*]:w-full max-md:[&>*]:min-w-0 max-md:[&_.field]:w-full max-md:[&_.field]:min-w-0 max-md:[&_select]:w-full',
              mo ? 'max-md:flex' : 'max-md:hidden',
            )}
          >
            {children}
          </div>
        </>
      ) : null}
      {cuoi}
    </div>
  );
}
