'use client';

import { GioInput, NgayInput } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';

/* Khoảng ngày + khung giờ dùng chung cho các bộ lọc (04/11/2026).

   Khung giờ áp cho TỪNG NGÀY trong khoảng ngày (vd. 01/11 – 04/11, 06:00 – 09:00 = các phiếu thu ca
   sáng của 4 ngày). Giờ "từ" lớn hơn giờ "đến" là khung qua nửa đêm (22:00 – 06:00). Hai đầu tính cả.
   Giá trị: ngày YYYY-MM-DD, giờ HH:mm, '' / undefined = không lọc đầu đó. */

export interface KhoangNgayGioValue {
  tuNgay?: string;
  denNgay?: string;
  tuGio?: string;
  denGio?: string;
}

interface Props {
  value: KhoangNgayGioValue;
  onChange: (value: KhoangNgayGioValue) => void;
  /** Tiền tố id cho các ô (nhãn trợ năng). */
  idPrefix: string;
  /** Có hiện hàng nhãn phía trên các ô không (màn dùng FormField) — mặc định nhãn nằm cùng hàng. */
  className?: string;
}

const O = 'field h-9 py-1.5 text-sm';

export function KhoangNgayGio({ value, onChange, idPrefix, className }: Props) {
  const t = useT();
  const doi = (patch: Partial<KhoangNgayGioValue>) => {
    const moi = { ...value, ...patch };
    for (const k of Object.keys(moi) as (keyof KhoangNgayGioValue)[]) if (!moi[k]) delete moi[k];
    onChange(moi);
  };
  const quaDem = Boolean(value.tuGio && value.denGio && value.tuGio > value.denGio);

  return (
    <div className={className ?? 'flex flex-wrap items-center gap-x-3 gap-y-2'}>
      <div className="flex items-center gap-1.5 text-xs text-muted">
        <label htmlFor={`${idPrefix}-tu-ngay`}>{t('loc.ngay')}</label>
        <NgayInput
          id={`${idPrefix}-tu-ngay`}
          aria-label={t('loc.tuNgay')}
          className={`${O} w-36`}
          value={value.tuNgay ?? ''}
          max={value.denNgay || undefined}
          onChange={(e) => doi({ tuNgay: e.target.value })}
        />
        <span aria-hidden>–</span>
        <NgayInput
          id={`${idPrefix}-den-ngay`}
          aria-label={t('loc.denNgay')}
          className={`${O} w-36`}
          value={value.denNgay ?? ''}
          min={value.tuNgay || undefined}
          onChange={(e) => doi({ denNgay: e.target.value })}
        />
      </div>
      <div className="flex items-center gap-1.5 text-xs text-muted">
        <label htmlFor={`${idPrefix}-tu-gio`}>{t('loc.khungGio')}</label>
        <GioInput
          id={`${idPrefix}-tu-gio`}
          aria-label={t('loc.tuGio')}
          className={O}
          value={value.tuGio ?? ''}
          onChange={(e) => doi({ tuGio: e.target.value })}
        />
        <span aria-hidden>–</span>
        <GioInput
          id={`${idPrefix}-den-gio`}
          aria-label={t('loc.denGio')}
          className={O}
          value={value.denGio ?? ''}
          onChange={(e) => doi({ denGio: e.target.value })}
        />
        {quaDem ? <span className="text-[11px] text-warn">{t('loc.quaDem')}</span> : null}
      </div>
    </div>
  );
}
