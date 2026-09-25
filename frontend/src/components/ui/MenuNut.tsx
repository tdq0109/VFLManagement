'use client';

import { useEffect, useId, useRef, useState, type KeyboardEvent, type ReactNode } from 'react';
import type { LucideIcon } from 'lucide-react';
import { cn } from '@/lib/utils';

/* Nút mở một danh sách thao tác nhỏ ("Thao tác khác ▾"). Dùng khi có nhiều
   thao tác phụ mà bày hết ra thành nút thì rối. Tự viết vì dự án chỉ có Radix
   Dialog: bấm ra ngoài hoặc Esc thì đóng, mũi tên lên/xuống di chuyển, focus
   quay về nút khi đóng. */

export interface MucMenu {
  id: string;
  nhan: string;
  icon?: LucideIcon;
  onChon: () => void;
  nguyHiem?: boolean;
  /** Kẻ vạch ngăn phía trên mục này (tách nhóm thao tác khó lùi). */
  tach?: boolean;
}

interface MenuNutProps {
  nhan: ReactNode;
  muc: readonly MucMenu[];
  /** Mở lên trên (nút nằm ở chân khung) hay xuống dưới. Mặc định lên. */
  huong?: 'len' | 'xuong';
  className?: string;
}

export function MenuNut({ nhan, muc, huong = 'len', className }: MenuNutProps) {
  const [mo, setMo] = useState(false);
  const goc = useRef<HTMLDivElement>(null);
  const nut = useRef<HTMLButtonElement>(null);
  const menuId = useId();

  useEffect(() => {
    if (!mo) return;
    const ngoai = (e: PointerEvent) => {
      if (goc.current && !goc.current.contains(e.target as Node)) setMo(false);
    };
    document.addEventListener('pointerdown', ngoai);
    // Focus mục đầu khi mở.
    requestAnimationFrame(() => goc.current?.querySelector<HTMLButtonElement>('[role="menuitem"]')?.focus());
    return () => document.removeEventListener('pointerdown', ngoai);
  }, [mo]);

  function dong() {
    setMo(false);
    nut.current?.focus();
  }

  function phim(e: KeyboardEvent<HTMLDivElement>) {
    if (e.key === 'Escape') {
      e.stopPropagation();
      dong();
      return;
    }
    if (e.key !== 'ArrowDown' && e.key !== 'ArrowUp') return;
    e.preventDefault();
    const ds = [...(goc.current?.querySelectorAll<HTMLButtonElement>('[role="menuitem"]') ?? [])];
    const i = ds.indexOf(document.activeElement as HTMLButtonElement);
    const k = e.key === 'ArrowDown' ? (i + 1) % ds.length : (i - 1 + ds.length) % ds.length;
    ds[k]?.focus();
  }

  if (muc.length === 0) return null;

  return (
    <div ref={goc} className={cn('relative', className)} onKeyDown={mo ? phim : undefined}>
      <button
        ref={nut}
        type="button"
        aria-haspopup="menu"
        aria-expanded={mo}
        aria-controls={mo ? menuId : undefined}
        onClick={() => setMo((v) => !v)}
        className="inline-flex h-10 items-center gap-1.5 whitespace-nowrap rounded-control border border-line bg-surface px-3 text-sm font-semibold text-ink transition-colors hover:bg-brand-soft"
      >
        {nhan}
      </button>
      {mo ? (
        <div
          id={menuId}
          role="menu"
          className={cn(
            'absolute left-0 z-20 min-w-[220px] rounded-card border border-line bg-surface p-1 shadow-menu',
            huong === 'len' ? 'bottom-full mb-2' : 'top-full mt-2',
          )}
        >
          {muc.map((m) => {
            const Icon = m.icon;
            return (
              <div key={m.id}>
                {m.tach ? <div className="my-1 border-t border-line" role="separator" /> : null}
                <button
                  type="button"
                  role="menuitem"
                  onClick={() => {
                    setMo(false);
                    m.onChon();
                  }}
                  className={cn(
                    'flex w-full items-center gap-2 rounded-control px-2.5 py-2 text-left text-sm transition-colors focus:outline-none',
                    m.nguyHiem ? 'text-bad hover:bg-pill-bad-bg focus:bg-pill-bad-bg' : 'text-ink hover:bg-brand-tint focus:bg-brand-tint',
                  )}
                >
                  {Icon ? <Icon className="h-4 w-4 shrink-0" aria-hidden /> : null}
                  {m.nhan}
                </button>
              </div>
            );
          })}
        </div>
      ) : null}
    </div>
  );
}
