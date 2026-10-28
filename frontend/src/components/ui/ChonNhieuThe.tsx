'use client';

import { useEffect, useId, useMemo, useRef, useState, type KeyboardEvent } from 'react';
import { Check, ChevronDown, X } from 'lucide-react';
import { useT } from '@/components/shell/NgonNguProvider';
import { cn } from '@/lib/utils';

/* Ô CHỌN NHIỀU DẠNG THẺ — các mục đã chọn hiện thành thẻ ngay trong ô, gõ để
   lọc, bấm hoặc Enter để tích / bỏ tích. Dùng cho trường hồ sơ (Quan tâm, Mục
   tiêu) nơi người xem cần thấy ngay đã chọn gì mà không phải mở ra.

   Khác MultiSelect (ô lọc có hộp tích): ở đây danh sách rỗng nghĩa là "chưa
   chọn", không phải "tất cả". Danh sách mở ra giữ nguyên thứ tự khai báo để
   mục không nhảy chỗ khi đang tích liên tiếp.

   Bàn phím: ↑/↓ di chuyển, Enter tích, Backspace ở ô trống bỏ thẻ cuối, Esc
   đóng. */

export interface MucThe {
  giaTri: string;
  nhan: string;
}

interface Props {
  id: string;
  muc: readonly MucThe[];
  giaTri: string[];
  onChange: (giaTri: string[]) => void;
  placeholder?: string;
  disabled?: boolean;
  /** Nối vào aria-describedby, ví dụ id của dòng lỗi/gợi ý của FormField. */
  moTaId?: string;
}

export function ChonNhieuThe({ id, muc, giaTri, onChange, placeholder, disabled, moTaId }: Props) {
  const t = useT();
  const uid = useId();
  const [mo, setMo] = useState(false);
  const [loc, setLoc] = useState('');
  const [tro, setTro] = useState(0);
  const boc = useRef<HTMLDivElement>(null);
  const o = useRef<HTMLInputElement>(null);

  const nhanCua = useMemo(() => new Map(muc.map((m) => [m.giaTri, m.nhan])), [muc]);
  const hien = useMemo(() => {
    const q = loc.trim().toLocaleLowerCase('vi');
    return q ? muc.filter((m) => m.nhan.toLocaleLowerCase('vi').includes(q)) : [...muc];
  }, [muc, loc]);

  useEffect(() => {
    if (!mo) return;
    function ngoai(e: MouseEvent) {
      if (boc.current && !boc.current.contains(e.target as Node)) setMo(false);
    }
    document.addEventListener('mousedown', ngoai);
    return () => document.removeEventListener('mousedown', ngoai);
  }, [mo]);

  /* Lọc bớt thì con trỏ có thể vượt cuối danh sách — kẹp lại khi dùng. */
  const troHt = Math.min(tro, Math.max(0, hien.length - 1));

  function tich(v: string) {
    onChange(giaTri.includes(v) ? giaTri.filter((x) => x !== v) : [...giaTri, v]);
  }

  function phim(e: KeyboardEvent<HTMLInputElement>) {
    if (e.key === 'ArrowDown') {
      e.preventDefault();
      setMo(true);
      setTro(Math.min(hien.length - 1, troHt + 1));
    } else if (e.key === 'ArrowUp') {
      e.preventDefault();
      setTro(Math.max(0, troHt - 1));
    } else if (e.key === 'Enter') {
      if (!mo) return;
      e.preventDefault();
      const m = hien[troHt];
      if (m) tich(m.giaTri);
    } else if (e.key === 'Escape') {
      if (mo) {
        e.preventDefault();
        setMo(false);
      }
    } else if (e.key === 'Backspace' && loc === '' && giaTri.length > 0) {
      onChange(giaTri.slice(0, -1));
    }
  }

  const dsId = `${uid}-ds`;

  return (
    <div ref={boc} className="relative">
      <div
        className={cn(
          'field flex min-h-10 cursor-text flex-wrap items-center gap-1.5 py-1.5 pr-8',
          disabled && 'pointer-events-none opacity-60',
        )}
        onMouseDown={(e) => {
          if (e.target === e.currentTarget) {
            e.preventDefault();
            o.current?.focus();
            setMo(true);
          }
        }}
      >
        {giaTri.map((v) => (
          <span
            key={v}
            className="inline-flex max-w-full items-center gap-1 rounded-full bg-ink py-0.5 pl-2.5 pr-1 text-xs font-semibold text-white"
          >
            <span className="truncate">{nhanCua.get(v) ?? v}</span>
            <button
              type="button"
              onClick={() => tich(v)}
              aria-label={t('chung.boChonMuc', { ten: nhanCua.get(v) ?? v })}
              className="inline-flex h-4 w-4 shrink-0 items-center justify-center rounded-full hover:bg-white/20"
            >
              <X className="h-3 w-3" aria-hidden />
            </button>
          </span>
        ))}
        <input
          ref={o}
          id={id}
          role="combobox"
          aria-expanded={mo}
          aria-controls={dsId}
          aria-autocomplete="list"
          aria-activedescendant={mo && hien[troHt] ? `${uid}-${troHt}` : undefined}
          aria-describedby={moTaId}
          disabled={disabled}
          value={loc}
          placeholder={giaTri.length === 0 ? placeholder : undefined}
          onChange={(e) => {
            setLoc(e.target.value);
            setMo(true);
            setTro(0);
          }}
          onFocus={() => setMo(true)}
          onKeyDown={phim}
          className="min-w-[4rem] flex-1 border-0 bg-transparent p-0 text-sm outline-none focus:ring-0"
        />
      </div>
      <ChevronDown
        className={cn('pointer-events-none absolute right-2.5 top-3 h-4 w-4 text-muted transition-transform', mo && 'rotate-180')}
        aria-hidden
      />

      {mo ? (
        <ul
          id={dsId}
          role="listbox"
          aria-multiselectable
          className="absolute inset-x-0 top-full z-30 mt-1 max-h-60 overflow-auto rounded-control border border-line bg-surface p-1 shadow-menu"
        >
          {hien.length === 0 ? (
            <li className="px-3 py-2 text-sm text-muted">{t('chung.khongCoMucKhop')}</li>
          ) : (
            hien.map((m, i) => {
              const chon = giaTri.includes(m.giaTri);
              return (
                <li
                  key={m.giaTri}
                  id={`${uid}-${i}`}
                  role="option"
                  aria-selected={chon}
                  onMouseDown={(e) => e.preventDefault()}
                  onMouseEnter={() => setTro(i)}
                  onClick={() => tich(m.giaTri)}
                  className={cn(
                    'my-0.5 flex cursor-pointer items-center gap-1.5 rounded-control px-3 py-2 text-sm',
                    chon ? 'bg-brand-soft font-semibold text-brand-ink' : 'text-ink',
                    i === troHt && !chon && 'bg-brand-tint',
                    i === troHt && chon && 'ring-1 ring-brand/40',
                  )}
                >
                  <span className="min-w-0 flex-1 truncate">{m.nhan}</span>
                  {chon ? <Check className="h-4 w-4 shrink-0" aria-hidden /> : null}
                </li>
              );
            })
          )}
        </ul>
      ) : null}
    </div>
  );
}
