'use client';

import { useId } from 'react';
import { useT } from '@/components/shell/NgonNguProvider';
import { useDebouncedValue } from '@/lib/hooks/useDebouncedValue';
import { fmtDateTime } from '@/lib/format';
import { useSoBienNhan } from '../hooks';
import type { SoBienNhan } from '../types';

/* Ô "Số biên nhận" (phản hồi 29/10): mẫu cố định BN-<mã CLB>-0001, phần chữ hiện sẵn — người thu chỉ
   gõ được chữ số, không gõ "loạn" được nữa.

   - Để trống: hệ thống cấp số kế tiếp (hiện ngay dưới ô). Đây là cách nên dùng — hai người thu cùng
     lúc không bao giờ đụng số.
   - CLB dùng cuống biên nhận giấy thì gõ đúng số in trên cuống. Số đã dùng → báo ngay khi gõ (không
     cần bấm lưu mới biết), và nút thu bị khoá. Backend vẫn kiểm lại dưới khoá lúc lưu. */

export interface KiemSoBienNhan {
  /** Kết quả gần nhất (số kế tiếp + kiểm số đã gõ). */
  data: SoBienNhan | undefined;
  /** Số đang gõ chưa được kiểm xong. */
  dangKiem: boolean;
  /** Không được lập phiếu với số đang gõ: sai mẫu hoặc trùng. */
  chan: boolean;
}

/** Kiểm số đang gõ. Dùng ở form cha để khoá nút thu, rồi đưa kết quả cho {@link OSoBienNhan}. */
export function useKiemSoBienNhan(locationId: string | undefined, so: string): KiemSoBienNhan {
  const tre = useDebouncedValue(so.trim(), 350);
  const q = useSoBienNhan(locationId, tre);
  const dangKiem = tre !== so.trim() || q.isFetching;
  const data = q.data;
  /* Kết quả cũ (placeholderData) của số khác không được dùng để chặn / cho qua. */
  const khopSo = !!data && !dangKiem;
  const chan = so.trim() !== '' && khopSo && (data.trung || !!data.loi);
  return { data, dangKiem, chan };
}

interface Props {
  value: string;
  onChange: (so: string) => void;
  kiem: KiemSoBienNhan;
  /** Lỗi từ backend sau khi bấm lưu (409 trùng số do người khác vừa dùng). */
  error?: string;
  disabled?: boolean;
}

export function OSoBienNhan({ value, onChange, kiem, error, disabled }: Props) {
  const t = useT();
  const uid = useId();
  const d = kiem.data;
  const tienTo = d?.tienTo ?? 'BN-';
  const goiYSo = d?.goiY ? d.goiY.slice(tienTo.length) : '';
  const go = value.trim();

  let dong: { cls: string; chu: string } | null = null;
  if (error) dong = { cls: 'text-bad', chu: error };
  else if (!go) dong = d ? { cls: 'text-muted', chu: t('phieuThu.soBienNhan.tuCap', { so: d.goiY }) } : null;
  else if (kiem.dangKiem) dong = { cls: 'text-muted', chu: t('phieuThu.soBienNhan.dangKiem') };
  else if (d?.loi) dong = { cls: 'text-bad', chu: d.loi };
  else if (d?.trung) {
    dong = {
      cls: 'text-bad',
      chu: t('phieuThu.soBienNhan.trung', {
        so: d.so ?? '',
        phieu: d.phieuTrungSo ?? '',
        nguoiNop: d.phieuTrungNguoiNop ?? '—',
        luc: d.phieuTrungLuc ? fmtDateTime(d.phieuTrungLuc) : '—',
      }),
    };
  } else if (d?.so) dong = { cls: 'text-ok', chu: t('phieuThu.soBienNhan.hopLe', { so: d.so }) };

  const vien = (error || kiem.chan) ? 'border-bad' : 'border-line';

  return (
    <div className="space-y-1">
      <label htmlFor={`${uid}-so`} className="text-sm font-medium text-ink">
        {t('phieuThu.soBienNhan')}
      </label>
      <div className={`flex items-stretch overflow-hidden rounded-control border ${vien} bg-surface focus-within:border-brand`}>
        <span className="flex items-center whitespace-nowrap border-r border-line bg-brand-tint px-2.5 font-mono text-sm text-muted">
          {tienTo}
        </span>
        <input
          id={`${uid}-so`}
          className="min-w-0 flex-1 bg-transparent px-2.5 py-2 font-mono text-sm tabular-nums text-ink outline-none"
          inputMode="numeric"
          autoComplete="off"
          maxLength={6}
          disabled={disabled}
          value={value}
          placeholder={goiYSo}
          aria-invalid={!!error || kiem.chan}
          aria-describedby={dong ? `${uid}-tt` : undefined}
          onChange={(e) => onChange(e.target.value.replace(/\D/g, '').slice(0, 6))}
        />
      </div>
      {dong ? (
        <p id={`${uid}-tt`} className={`text-xs ${dong.cls}`} role={dong.cls === 'text-bad' ? 'alert' : undefined}>
          {dong.chu}
        </p>
      ) : null}
    </div>
  );
}
