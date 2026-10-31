'use client';

import { useEffect, useRef, useState, type InputHTMLAttributes } from 'react';
import { CalendarDays } from 'lucide-react';
import { cn } from '@/lib/utils';

/* Ô nhập ngày LUÔN hiện ngày/tháng/năm (phản hồi 31/10/2026).

   `<input type="date">` gốc vẽ theo NGÔN NGỮ CỦA TRÌNH DUYỆT: Edge / Chrome tiếng Anh hiện
   mm/dd/yyyy — người Việt đọc 03/11 thành 3 tháng 11 trong khi máy hiểu 11 tháng 3. Không thuộc tính
   HTML nào ép được thứ tự ấy, nên ô này là ô CHỮ có mặt nạ dd/mm/yyyy, kèm nút lịch mở bảng chọn gốc
   (showPicker) để vẫn bấm chọn được.

   Giá trị vào / ra GIỮ NGUYÊN định dạng của ô gốc (YYYY-MM-DD, YYYY-MM-DDTHH:mm, YYYY-MM) và
   onChange nhận `{ target: { value } }` — chỗ gọi chỉ đổi tên thẻ, không đổi logic. */

type Kieu = 'date' | 'datetime-local' | 'month';

type Goc = Omit<InputHTMLAttributes<HTMLInputElement>, 'type' | 'value' | 'onChange' | 'defaultValue' | 'min' | 'max'>;

interface Props extends Goc {
  /** ISO như ô gốc; '' = trống. */
  value: string;
  /** Bỏ trống khi ô chỉ để xem (readOnly). */
  onChange?: (event: { target: { value: string } }) => void;
  min?: string;
  max?: string;
}

const pad = (n: number) => String(n).padStart(2, '0');

/** Mặt nạ hiển thị của từng kiểu: vị trí chèn dấu phân cách sau N chữ số. */
const MAT_NA: Record<Kieu, { mau: string; tach: Record<number, string>; soChuSo: number }> = {
  date: { mau: 'dd/mm/yyyy', tach: { 2: '/', 4: '/' }, soChuSo: 8 },
  'datetime-local': { mau: 'dd/mm/yyyy hh:mm', tach: { 2: '/', 4: '/', 8: ' ', 10: ':' }, soChuSo: 12 },
  month: { mau: 'mm/yyyy', tach: { 2: '/' }, soChuSo: 6 },
};

/** ISO → chữ hiển thị. */
export function isoSangHienThi(kieu: Kieu, iso: string): string {
  if (!iso) return '';
  if (kieu === 'month') {
    const m = /^(\d{4})-(\d{2})/.exec(iso);
    return m ? `${m[2]}/${m[1]}` : '';
  }
  const m = /^(\d{4})-(\d{2})-(\d{2})(?:T(\d{2}):(\d{2}))?/.exec(iso);
  if (!m) return '';
  const ngay = `${m[3]}/${m[2]}/${m[1]}`;
  return kieu === 'datetime-local' ? `${ngay} ${m[4] ?? '00'}:${m[5] ?? '00'}` : ngay;
}

/** Chữ hiển thị (đủ chữ số) → ISO; null khi chưa đủ hoặc ngày không có thật (31/02, 25:00). */
export function hienThiSangIso(kieu: Kieu, chu: string): string | null {
  const so = chu.replace(/\D/g, '');
  if (so.length !== MAT_NA[kieu].soChuSo) return null;
  if (kieu === 'month') {
    const thang = Number(so.slice(0, 2));
    const nam = Number(so.slice(2, 6));
    if (thang < 1 || thang > 12 || nam < 1900) return null;
    return `${nam}-${pad(thang)}`;
  }
  const ngay = Number(so.slice(0, 2));
  const thang = Number(so.slice(2, 4));
  const nam = Number(so.slice(4, 8));
  const d = new Date(nam, thang - 1, ngay);
  if (nam < 1900 || d.getFullYear() !== nam || d.getMonth() !== thang - 1 || d.getDate() !== ngay) return null;
  const iso = `${nam}-${pad(thang)}-${pad(ngay)}`;
  if (kieu === 'date') return iso;
  const gio = Number(so.slice(8, 10));
  const phut = Number(so.slice(10, 12));
  if (gio > 23 || phut > 59) return null;
  return `${iso}T${pad(gio)}:${pad(phut)}`;
}

/** Gõ tới đâu chèn dấu phân cách tới đó: "3110" → "31/10". */
function apMatNa(kieu: Kieu, chu: string): string {
  const { tach, soChuSo } = MAT_NA[kieu];
  const so = chu.replace(/\D/g, '').slice(0, soChuSo);
  let ra = '';
  for (let i = 0; i < so.length; i++) {
    if (i > 0 && tach[i]) ra += tach[i];
    ra += so[i];
  }
  return ra;
}

/** Lớp độ rộng / flex thuộc về khung bao, còn lại thuộc về ô chữ. */
function tachLop(className?: string): { khung: string; o: string } {
  const khung: string[] = [];
  const o: string[] = [];
  for (const lop of (className ?? '').split(/\s+/).filter(Boolean)) {
    if (/^(w-|min-w-|max-w-|flex-|basis-|grow|shrink|self-|col-span|row-span)/.test(lop)) khung.push(lop);
    else o.push(lop);
  }
  return { khung: khung.join(' '), o: o.join(' ') };
}

function TaoONgay(kieu: Kieu) {
  function ONgay({ value, onChange, min, max, className, disabled, readOnly, onBlur, placeholder, ...con }: Props) {
    const [chu, setChu] = useState(() => isoSangHienThi(kieu, value));
    const dangGo = useRef(false);
    const goc = useRef<HTMLInputElement>(null);

    /* Giá trị đổi từ bên ngoài (chọn trên lịch, form đặt lại) → vẽ lại, trừ lúc người dùng đang gõ dở. */
    useEffect(() => {
      if (!dangGo.current) setChu(isoSangHienThi(kieu, value));
    }, [value]);

    const { khung, o } = tachLop(className);

    function moLich() {
      const el = goc.current;
      if (!el || disabled || readOnly) return;
      try {
        el.showPicker();
      } catch {
        el.focus();
        el.click();
      }
    }

    return (
      <span className={cn('relative block', khung)}>
        <input
          {...con}
          type="text"
          inputMode="numeric"
          autoComplete="off"
          className={cn(o, 'w-full pr-8 tabular-nums')}
          placeholder={placeholder ?? MAT_NA[kieu].mau}
          value={chu}
          disabled={disabled}
          readOnly={readOnly}
          onChange={(e) => {
            dangGo.current = true;
            const moi = apMatNa(kieu, e.target.value);
            setChu(moi);
            if (moi === '') {
              onChange?.({ target: { value: '' } });
              return;
            }
            const iso = hienThiSangIso(kieu, moi);
            if (iso !== null) onChange?.({ target: { value: iso } });
          }}
          onBlur={(e) => {
            dangGo.current = false;
            /* Gõ dở hoặc sai (31/02) thì trả về giá trị đang giữ — không lưu ngầm một ngày khác. */
            setChu(isoSangHienThi(kieu, value));
            onBlur?.(e);
          }}
        />
        <button
          type="button"
          tabIndex={-1}
          aria-hidden
          disabled={disabled || readOnly}
          onClick={moLich}
          className="absolute inset-y-0 right-0 flex w-8 items-center justify-center text-muted hover:text-brand-ink disabled:opacity-50"
        >
          <CalendarDays className="h-4 w-4" />
        </button>
        {/* Ô gốc ẩn: chỉ để mở bảng chọn của trình duyệt và nhận ngày đã chọn. */}
        <input
          ref={goc}
          type={kieu}
          tabIndex={-1}
          aria-hidden
          className="pointer-events-none absolute bottom-0 right-0 h-px w-px opacity-0"
          value={value}
          min={min}
          max={max}
          onChange={(e) => {
            dangGo.current = false;
            setChu(isoSangHienThi(kieu, e.target.value));
            onChange?.({ target: { value: e.target.value } });
          }}
        />
      </span>
    );
  }
  return ONgay;
}

/** Thay `<input type="date">` — hiện dd/mm/yyyy, giá trị YYYY-MM-DD. */
export const NgayInput = TaoONgay('date');
/** Thay `<input type="datetime-local">` — hiện dd/mm/yyyy hh:mm, giá trị YYYY-MM-DDTHH:mm. */
export const NgayGioInput = TaoONgay('datetime-local');
/** Thay `<input type="month">` — hiện mm/yyyy, giá trị YYYY-MM. */
export const ThangInput = TaoONgay('month');
