'use client';

import { useEffect, useRef, useState, type InputHTMLAttributes } from 'react';
import { Clock } from 'lucide-react';
import { cn } from '@/lib/utils';

/* Ô nhập GIỜ luôn hiện 24h hh:mm (04/11/2026).

   Cùng lý do với NgayInput: `<input type="time">` vẽ theo ngôn ngữ trình duyệt, Edge / Chrome tiếng
   Anh hiện 12h kèm AM/PM. Đây là ô chữ có mặt nạ hh:mm; giá trị vào / ra là "HH:mm" hoặc '' khi trống. */

type Goc = Omit<InputHTMLAttributes<HTMLInputElement>, 'type' | 'value' | 'onChange' | 'defaultValue'>;

interface Props extends Goc {
  value: string;
  onChange?: (event: { target: { value: string } }) => void;
}

const pad = (n: number) => String(n).padStart(2, '0');

/** "0930" / "09:30" / "9:30" → "09:30"; null khi chưa đủ hoặc sai (25:00, 10:75). */
export function chuSangGio(chu: string): string | null {
  const so = chu.replace(/\D/g, '');
  if (so.length !== 4) return null;
  const gio = Number(so.slice(0, 2));
  const phut = Number(so.slice(2, 4));
  if (gio > 23 || phut > 59) return null;
  return `${pad(gio)}:${pad(phut)}`;
}

function apMatNa(chu: string): string {
  const so = chu.replace(/\D/g, '').slice(0, 4);
  return so.length > 2 ? `${so.slice(0, 2)}:${so.slice(2)}` : so;
}

export function GioInput({ value, onChange, className, onBlur, placeholder, ...con }: Props) {
  const [chu, setChu] = useState(value);
  const dangGo = useRef(false);

  useEffect(() => {
    if (!dangGo.current) setChu(value);
  }, [value]);

  return (
    <span className="relative block w-24">
      <input
        {...con}
        type="text"
        inputMode="numeric"
        autoComplete="off"
        className={cn(className, 'w-full pr-7 tabular-nums')}
        placeholder={placeholder ?? 'hh:mm'}
        value={chu}
        onChange={(e) => {
          dangGo.current = true;
          const moi = apMatNa(e.target.value);
          setChu(moi);
          if (moi === '') {
            onChange?.({ target: { value: '' } });
            return;
          }
          const gio = chuSangGio(moi);
          if (gio !== null) onChange?.({ target: { value: gio } });
        }}
        onBlur={(e) => {
          dangGo.current = false;
          setChu(value);
          onBlur?.(e);
        }}
      />
      <Clock aria-hidden className="pointer-events-none absolute right-2 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-muted" />
    </span>
  );
}
