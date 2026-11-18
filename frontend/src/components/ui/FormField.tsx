'use client';

import { Children, cloneElement, isValidElement, useId, type ReactElement, type ReactNode } from 'react';
import { ChonMot } from './ChonMot';
import { GioInput } from './GioInput';
import { MoneyInput } from './MoneyInput';
import { NgayGioInput, NgayInput, ThangInput } from './NgayInput';

/* Bọc một ô nhập: nhãn + gợi ý + lỗi. Dùng chung cho mọi form. Không nhầm với
   class `.field` trong globals.css (kiểu dáng của chính ô input).

   Khi con là MỘT ô nhập (input / select / textarea, hoặc MoneyInput, NgayInput,
   ThangInput, NgayGioInput, GioInput, ChonMot), FormField tự:
   - gắn id cho ô (nếu chưa có) và nối nhãn vào ô — bấm nhãn là vào ô;
   - gắn `aria-invalid` khi có lỗi và `aria-describedby` trỏ tới lỗi / gợi ý,
     để trình đọc màn hình đọc lỗi khi con trỏ vào ô, và `focusLoiDau()` tìm
     được ô lỗi đầu tiên.
   Con là thứ khác (một cụm nhiều ô, MultiSelect…) thì giữ nguyên như cũ. */

const O_NHAP_CON = new Set<unknown>([MoneyInput, NgayInput, NgayGioInput, ThangInput, GioInput, ChonMot]);

interface FormFieldProps {
  label: ReactNode;
  htmlFor?: string;
  error?: string;
  required?: boolean;
  hint?: ReactNode;
  children: ReactNode;
}

type PropsO = { id?: string; 'aria-invalid'?: unknown; 'aria-describedby'?: string };

function laONhap(con: ReactNode): con is ReactElement<PropsO> {
  if (!isValidElement(con)) return false;
  return con.type === 'input' || con.type === 'select' || con.type === 'textarea' || O_NHAP_CON.has(con.type);
}

export function FormField({ label, htmlFor, error, required, hint, children }: FormFieldProps) {
  const uid = useId();
  const idLoi = `${uid}-loi`;
  const idGoiY = `${uid}-goi-y`;
  const con = Children.count(children) === 1 ? Children.only(children) : null;

  let noiDung = children;
  let idO = htmlFor;
  if (laONhap(con)) {
    idO = htmlFor ?? con.props.id ?? `${uid}-o`;
    const moTa = [con.props['aria-describedby'], error ? idLoi : hint ? idGoiY : undefined]
      .filter(Boolean)
      .join(' ');
    noiDung = cloneElement(con, {
      id: con.props.id ?? idO,
      'aria-invalid': error ? true : con.props['aria-invalid'],
      'aria-describedby': moTa || undefined,
    });
  }

  return (
    <div className="space-y-1" data-loi={error ? '' : undefined}>
      <label htmlFor={idO} className="text-sm font-medium text-ink">
        {label}
        {required ? <span className="text-bad"> *</span> : null}
      </label>
      {noiDung}
      {hint && !error ? (
        <p id={idGoiY} className="text-xs text-muted">
          {hint}
        </p>
      ) : null}
      {error ? (
        <p id={idLoi} className="text-xs text-bad">
          {error}
        </p>
      ) : null}
    </div>
  );
}
