'use client';

import type { ReactNode } from 'react';
import { cn } from '@/lib/utils';

/* Khung báo cáo số liệu của màn Nhân sự: dải số tổng ở trên (ô KPI gọn) và
   bảng bên dưới. Giữ mọi bảng lương cùng một bố cục. */

export interface OSo {
  nhan: string;
  giaTri: string;
  /** Chữ nhỏ dưới số. */
  phu?: string;
  noiBat?: boolean;
}

export function DaiSo({ o, className }: { o: readonly OSo[]; className?: string }) {
  return (
    <div className={cn('grid grid-cols-2 gap-2 sm:grid-cols-4', className)}>
      {o.map((x) => (
        <div
          key={x.nhan}
          className={cn(
            'rounded-card border px-3 py-2',
            x.noiBat ? 'border-brand/30 bg-brand-tint' : 'border-line bg-surface',
          )}
        >
          <p className="text-xs text-muted">{x.nhan}</p>
          <p className="text-lg font-bold tabular-nums text-ink">{x.giaTri}</p>
          {x.phu ? <p className="text-[11px] text-muted">{x.phu}</p> : null}
        </div>
      ))}
    </div>
  );
}

/** Dòng ghi chú cách tính dưới bảng — chữ nhỏ, một đoạn. */
export function GhiChuCachTinh({ children }: { children: ReactNode }) {
  return <p className="text-xs leading-relaxed text-muted">{children}</p>;
}
