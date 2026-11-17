'use client';

import { NgayInput } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { cn } from '@/lib/utils';
import type { OHoSo } from '../../hoSoMoRong';

/* Ô nhập một mục hồ sơ mở rộng (chọn / chữ / số / ngày / ghi chú) theo khai báo O_HO_SO.
   Dùng chung cho form Hồ sơ khách và form Tiếp nhận lead. id = `hsmr-<khoá>` (chip "còn thiếu"
   cuộn tới đúng ô). */
export function ONhapHoSo({
  o,
  giaTri,
  lyDoNa,
  onChange,
}: {
  o: OHoSo;
  giaTri: string;
  /** Ô từng đánh dấu "Không áp dụng" — hiện lý do làm placeholder. Nhập giá trị là gỡ đánh dấu. */
  lyDoNa?: string;
  onChange: (v: string) => void;
}) {
  const t = useT();
  const id = `hsmr-${o.khoa}`;
  const ph = lyDoNa ? t('lead.hsmr.khongApDung', { lyDo: lyDoNa }) : o.goiY ? t(`lead.hsmr.goiY.${o.khoa}`) : undefined;
  if (o.kieu === 'select') {
    return (
      <select id={id} className="field" value={giaTri} onChange={(e) => onChange(e.target.value)}>
        <option value="">{ph ?? t('lead.hsmr.chuaChon')}</option>
        {o.luaChon?.map((v) => (
          <option key={v} value={v}>
            {o.khoa === 'gioiTinh' ? t(`lead.hsmr.gioiTinh.${v}`) : v}
          </option>
        ))}
        {giaTri && !o.luaChon?.includes(giaTri) ? <option value={giaTri}>{giaTri}</option> : null}
      </select>
    );
  }
  if (o.kieu === 'textarea') {
    return (
      <textarea id={id} rows={2} className="field resize-none" placeholder={ph} value={giaTri} onChange={(e) => onChange(e.target.value)} />
    );
  }
  /* 31/10: ngày luôn hiện dd/mm/yyyy, không theo ngôn ngữ trình duyệt. */
  if (o.kieu === 'date') {
    return <NgayInput id={id} className="field" value={giaTri} onChange={(e) => onChange(e.target.value)} />;
  }
  return (
    <input
      id={id}
      className={cn('field', o.kieu === 'number' && 'tabular-nums')}
      type={o.kieu === 'number' ? 'number' : 'text'}
      inputMode={o.kieu === 'number' ? 'numeric' : o.khoa === 'sdtKhanCap' ? 'tel' : undefined}
      placeholder={ph}
      value={giaTri}
      onChange={(e) => onChange(e.target.value)}
    />
  );
}
