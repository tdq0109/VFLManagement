'use client';

import { useId, useRef, useState } from 'react';
import { ImagePlus, Trash2 } from 'lucide-react';
import { useT } from '@/components/shell/NgonNguProvider';
import { thuNhoAnh } from './thuNhoAnh';

/* Ô ảnh bill chuyển khoản / hoá đơn quẹt thẻ (tuỳ chọn) — thay cho ô "mã giao dịch" gõ tay
   (phản hồi 29/10). Ảnh được thu nhỏ ở trình duyệt rồi trả lên dạng data URL; backend kiểm lại
   loại tệp và kích thước. Trên điện thoại, nút chọn mở được cả máy ảnh lẫn thư viện ảnh. */

interface Props {
  /** Data URL ảnh đã chọn, null = chưa có. */
  value: string | null;
  onChange: (dataUrl: string | null) => void;
  error?: string;
  disabled?: boolean;
  /** Nhãn khác "Ảnh bill (tuỳ chọn)". */
  label?: string;
}

export function ChonAnhBill({ value, onChange, error, disabled, label }: Props) {
  const t = useT();
  const uid = useId();
  const input = useRef<HTMLInputElement>(null);
  const [dangXuLy, setDangXuLy] = useState(false);
  const [loi, setLoi] = useState<string | null>(null);

  async function khiChon(f: File | undefined) {
    if (!f) return;
    setLoi(null);
    setDangXuLy(true);
    try {
      onChange(await thuNhoAnh(f));
    } catch (e) {
      setLoi(t((e as Error).message === 'qua-lon' ? 'phieuThu.anhBill.quaLon' : 'phieuThu.anhBill.loiDoc'));
    } finally {
      setDangXuLy(false);
      /* Cho chọn lại đúng tệp vừa bỏ. */
      if (input.current) input.current.value = '';
    }
  }

  const baoLoi = loi ?? error;

  return (
    <div className="space-y-1">
      <label htmlFor={`${uid}-tep`} className="text-sm font-medium text-ink">
        {label ?? t('phieuThu.anhBill')}
      </label>
      <input
        ref={input}
        id={`${uid}-tep`}
        type="file"
        accept="image/jpeg,image/png,image/webp,image/*"
        className="sr-only"
        disabled={disabled || dangXuLy}
        onChange={(e) => void khiChon(e.target.files?.[0])}
      />
      {value ? (
        <div className="flex items-start gap-3">
          {/* eslint-disable-next-line @next/next/no-img-element -- data URL cục bộ, không qua next/image */}
          <img
            src={value}
            alt={t('phieuThu.anhBill')}
            className="h-24 w-auto max-w-[10rem] rounded-control border border-line object-contain"
          />
          <div className="flex flex-col items-start gap-1.5 text-xs">
            <button
              type="button"
              className="font-medium text-brand hover:underline disabled:opacity-50"
              disabled={disabled || dangXuLy}
              onClick={() => input.current?.click()}
            >
              {t('phieuThu.anhBill.doi')}
            </button>
            <button
              type="button"
              className="inline-flex items-center gap-1 text-muted hover:text-bad disabled:opacity-50"
              disabled={disabled || dangXuLy}
              onClick={() => onChange(null)}
            >
              <Trash2 size={12} aria-hidden /> {t('phieuThu.anhBill.bo')}
            </button>
          </div>
        </div>
      ) : (
        <button
          type="button"
          className="flex w-full items-center justify-center gap-2 rounded-control border border-dashed border-line px-3 py-3 text-sm text-muted hover:border-brand hover:text-brand disabled:opacity-50"
          disabled={disabled || dangXuLy}
          onClick={() => input.current?.click()}
        >
          <ImagePlus size={16} aria-hidden />
          {dangXuLy ? t('phieuThu.anhBill.dangXuLy') : t('phieuThu.anhBill.chon')}
        </button>
      )}
      {baoLoi ? (
        <p className="text-xs text-bad">{baoLoi}</p>
      ) : (
        <p className="text-xs text-muted">{t('phieuThu.anhBill.goiY')}</p>
      )}
    </div>
  );
}
