'use client';

import { useEffect, useId, useMemo, useRef, useState } from 'react';
import { ChevronDown, X } from 'lucide-react';
import { useT } from '@/components/shell/NgonNguProvider';
import { normalize } from '@/lib/format';
import { cn } from '@/lib/utils';
import type { MucChon } from './MultiSelect';

/* Ô CHỌN MỘT CÓ TÌM — thay `<select>` khi danh sách dài (>15 mục) hoặc là danh
   sách người (nhân viên, sale, khách). Gõ vài chữ, không dấu cũng được, để lọc.
   Mẫu combobox của WAI-ARIA: ô nhập role="combobox" + danh sách role="listbox".

   Bàn phím: gõ để lọc · ↓/↑ đi qua các mục · Enter chọn · Esc đóng (không đóng
   Drawer bên ngoài) · Tab rời ô (bỏ chữ đang gõ dở, giữ giá trị cũ).
   Đóng thì Enter thuộc về useEnterChuyenO (sang ô kế); đang mở thì Enter là chọn. */

interface ChonMotProps<T extends string> {
  muc: readonly MucChon<T>[];
  giaTri: T | null | '';
  onChange: (giaTri: T | null) => void;
  id?: string;
  'aria-label'?: string;
  'aria-invalid'?: boolean | 'true' | 'false';
  'aria-describedby'?: string;
  placeholder?: string;
  /** Hiện nút ✕ để bỏ chọn. */
  coTheXoa?: boolean;
  disabled?: boolean;
  className?: string;
}

export function ChonMot<T extends string>({
  muc,
  giaTri,
  onChange,
  id,
  placeholder,
  coTheXoa = false,
  disabled,
  className,
  ...aria
}: ChonMotProps<T>) {
  const t = useT();
  const uid = useId();
  const idDs = `${uid}-ds`;
  const [mo, setMo] = useState(false);
  const [chu, setChu] = useState<string | null>(null); // null = không gõ dở, hiện nhãn mục đang chọn
  const [sang, setSang] = useState(0);
  const dsRef = useRef<HTMLUListElement>(null);

  const dangChon = muc.find((m) => m.giaTri === giaTri);
  const hienThi = useMemo(() => {
    const q = chu === null ? '' : normalize(chu);
    if (!q) return muc;
    return muc.filter((m) => normalize(m.nhan).includes(q) || normalize(m.phu ?? '').includes(q));
  }, [muc, chu]);

  /* Mục sáng luôn nhìn thấy khi đi bằng phím mũi tên. */
  useEffect(() => {
    if (!mo) return;
    dsRef.current?.querySelector<HTMLElement>(`[data-vi-tri="${sang}"]`)?.scrollIntoView({ block: 'nearest' });
  }, [mo, sang]);

  function moDs() {
    if (disabled) return;
    const i = hienThi.findIndex((m) => m.giaTri === giaTri);
    setSang(i >= 0 ? i : 0);
    setMo(true);
  }

  function dong() {
    setMo(false);
    setChu(null);
  }

  function chon(m: MucChon<T>) {
    onChange(m.giaTri);
    dong();
  }

  const idSang = mo && hienThi[sang] ? `${uid}-m-${sang}` : undefined;

  return (
    <div className={cn('relative', className)}>
      <input
        {...aria}
        id={id}
        type="text"
        role="combobox"
        aria-expanded={mo}
        aria-controls={idDs}
        aria-autocomplete="list"
        aria-activedescendant={idSang}
        autoComplete="off"
        disabled={disabled}
        placeholder={placeholder ?? t('chon.goDeTim')}
        value={chu ?? dangChon?.nhan ?? ''}
        onClick={() => {
          if (!mo) moDs();
        }}
        onChange={(e) => {
          setChu(e.target.value);
          setSang(0);
          setMo(true);
        }}
        onBlur={dong}
        onKeyDown={(e) => {
          if (e.key === 'ArrowDown') {
            e.preventDefault();
            if (!mo) moDs();
            else setSang((i) => Math.min(i + 1, hienThi.length - 1));
          } else if (e.key === 'ArrowUp') {
            e.preventDefault();
            if (mo) setSang((i) => Math.max(i - 1, 0));
          } else if (e.key === 'Enter' && mo) {
            /* Đang mở: Enter là chọn. preventDefault để useEnterChuyenO và form không giành phím. */
            e.preventDefault();
            const m = hienThi[sang];
            if (m && !e.nativeEvent.isComposing) chon(m);
          } else if (e.key === 'Escape' && mo) {
            e.preventDefault();
            dong();
          }
        }}
        className={cn('field', coTheXoa && dangChon ? 'pr-14' : 'pr-8')}
      />

      <span className="pointer-events-none absolute inset-y-0 right-2 flex items-center">
        <ChevronDown className={cn('h-4 w-4 text-muted transition-transform', mo && 'rotate-180')} aria-hidden />
      </span>
      {coTheXoa && dangChon && !disabled ? (
        <button
          type="button"
          tabIndex={-1}
          aria-label={t('chon.boChon')}
          title={t('chon.boChon')}
          onMouseDown={(e) => e.preventDefault()}
          onClick={() => onChange(null)}
          className="absolute inset-y-0 right-7 flex items-center px-1 text-muted hover:text-ink"
        >
          <X className="h-3.5 w-3.5" aria-hidden />
        </button>
      ) : null}

      {mo ? (
        <ul
          ref={dsRef}
          id={idDs}
          role="listbox"
          aria-label={aria['aria-label']}
          /* Bấm vào danh sách (cả thanh cuộn) không làm ô mất tiêu điểm. */
          onMouseDown={(e) => e.preventDefault()}
          className="absolute z-30 mt-1 max-h-64 w-full min-w-[15rem] overflow-auto rounded-control border border-line bg-surface p-1 shadow-menu"
        >
          {hienThi.map((m, i) => (
            <li
              key={m.giaTri}
              id={`${uid}-m-${i}`}
              data-vi-tri={i}
              role="option"
              aria-selected={m.giaTri === giaTri}
              onMouseEnter={() => setSang(i)}
              onClick={() => chon(m)}
              className={cn(
                'cursor-pointer rounded-[8px] px-2 py-1.5 text-sm max-xl:py-2.5',
                i === sang && 'bg-brand-tint',
                m.giaTri === giaTri && 'font-semibold text-brand-ink',
              )}
            >
              <span className="block truncate">{m.nhan}</span>
              {m.phu ? <span className="block truncate text-xs text-muted">{m.phu}</span> : null}
            </li>
          ))}
          {hienThi.length === 0 ? (
            <li role="presentation" className="px-2 py-3 text-center text-xs text-muted">
              {t('chon.khongCoMuc')}
            </li>
          ) : null}
        </ul>
      ) : null}
    </div>
  );
}
