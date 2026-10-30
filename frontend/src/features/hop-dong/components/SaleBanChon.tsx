'use client';

import { useId } from 'react';
import { UserPlus, X } from 'lucide-react';
import { FormField } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';

/* Sale bán của hợp đồng (phản hồi 30/10/2026).

   Lead chỉ có MỘT sale phụ trách; hợp đồng thì ghi được tối đa HAI sale bán. Doanh số chia đều theo
   số người, mỗi sale được tính 1 hợp đồng chốt. Sale phụ trách lead (nếu có) luôn đứng đầu và không
   gỡ được — backend kiểm lại (`saleBanIds`). Ai lập hợp đồng cũng thêm được sale đồng bán. */

export const SALE_BAN_TOI_DA = 2;

export interface NguoiBan {
  id: string;
  hoTen: string;
}

interface Props {
  /** Id đang chọn, theo thứ tự (người đầu là sale phụ trách lead khi có). */
  value: string[];
  onChange: (ids: string[]) => void;
  /** Danh sách sale chọn được. */
  options: readonly NguoiBan[];
  /** Sale phụ trách lead — khoá, không gỡ được. */
  saleChinhId?: string;
  /** Tên của các id không nằm trong `options` (vd sale đã nghỉ, ghi từ trước). */
  tenDaBiet?: readonly NguoiBan[];
  error?: string;
  disabled?: boolean;
}

export function SaleBanChon({ value, onChange, options, saleChinhId, tenDaBiet = [], error, disabled }: Props) {
  const t = useT();
  const uid = useId();
  const ten = (id: string) =>
    options.find((o) => o.id === id)?.hoTen ?? tenDaBiet.find((o) => o.id === id)?.hoTen ?? id;
  const conChon = options.filter((o) => !value.includes(o.id));
  const coTheThem = value.length < SALE_BAN_TOI_DA && conChon.length > 0;

  return (
    <FormField
      label={t('hopDong.saleBan.nhan')}
      htmlFor={`${uid}-them`}
      error={error}
      hint={value.length > 1 ? t('hopDong.saleBan.chiaDeu', { so: value.length }) : t('hopDong.saleBan.goiY')}
    >
      <div className="flex flex-wrap items-center gap-1.5">
        {value.map((id) => {
          const khoa = id === saleChinhId;
          return (
            <span
              key={id}
              className="inline-flex items-center gap-1 rounded-full border border-line bg-surface px-2.5 py-1 text-xs font-medium text-ink"
            >
              {ten(id)}
              {khoa ? (
                <span className="text-[10px] font-normal text-muted">{t('hopDong.saleBan.phuTrachLead')}</span>
              ) : (
                <button
                  type="button"
                  disabled={disabled}
                  aria-label={t('hopDong.saleBan.go', { ten: ten(id) })}
                  className="text-muted hover:text-bad"
                  onClick={() => onChange(value.filter((x) => x !== id))}
                >
                  <X className="h-3 w-3" aria-hidden />
                </button>
              )}
            </span>
          );
        })}
        {coTheThem ? (
          <label className="inline-flex items-center gap-1 text-xs text-brand-ink">
            <UserPlus className="h-3.5 w-3.5" aria-hidden />
            <span className="sr-only">{t('hopDong.saleBan.them')}</span>
            <select
              id={`${uid}-them`}
              className="field h-8 w-auto py-1 text-xs"
              value=""
              disabled={disabled}
              onChange={(e) => {
                if (e.target.value) onChange([...value, e.target.value]);
              }}
            >
              <option value="">
                {value.length === 0 ? t('hopDong.saleBan.chon') : t('hopDong.saleBan.them')}
              </option>
              {conChon.map((o) => (
                <option key={o.id} value={o.id}>
                  {o.hoTen}
                </option>
              ))}
            </select>
          </label>
        ) : null}
      </div>
    </FormField>
  );
}
