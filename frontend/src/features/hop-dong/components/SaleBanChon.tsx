'use client';

import { useId } from 'react';
import { UserPlus, X } from 'lucide-react';
import { ChonMot, FormField } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';

/* Nhân viên tư vấn (người bán) của hợp đồng (phản hồi 30/10/2026).

   Lead chỉ có MỘT người phụ trách; hợp đồng thì ghi được tối đa HAI nhân viên tư vấn — Sale hoặc PT.
   Doanh số chia đều theo số người, mỗi người được tính 1 hợp đồng chốt. Ai lập hợp đồng cũng thêm được.
   15/12/2026: người điền sẵn (phụ trách lead, Sale take care, người bán gần nhất) chỉ là gợi ý — gỡ / đổi
   được; backend ghi nhật ký khi hợp đồng bỏ người gợi ý. */

export const SALE_BAN_TOI_DA = 2;

export interface NguoiBan {
  id: string;
  hoTen: string;
  /** Sale hay PT — chỉ để hiển thị cạnh tên. */
  nhom?: 'sale' | 'pt';
}

/**
 * Nhân viên tư vấn chọn được: Sale và PT của danh mục lead, mỗi người một lần (người vừa là Sale vừa
 * là PT tính là Sale).
 */
export function nguoiTuVanTuDanhMuc(
  danhMuc?: { sale: readonly { id: string; hoTen: string }[]; hlv: readonly { id: string; hoTen: string }[] },
): NguoiBan[] {
  const ra = new Map<string, NguoiBan>();
  for (const s of danhMuc?.sale ?? []) if (!ra.has(s.id)) ra.set(s.id, { id: s.id, hoTen: s.hoTen, nhom: 'sale' });
  for (const s of danhMuc?.hlv ?? []) if (!ra.has(s.id)) ra.set(s.id, { id: s.id, hoTen: s.hoTen, nhom: 'pt' });
  return [...ra.values()];
}

interface Props {
  /** Id đang chọn, theo thứ tự (người đầu là sale phụ trách lead khi có). */
  value: string[];
  onChange: (ids: string[]) => void;
  /** Danh sách sale chọn được. */
  options: readonly NguoiBan[];
  /** Suggested seller (lead owner, take-care Sale…): labelled, still removable. */
  saleChinhId?: string;
  /** Label next to the suggested seller; default "phụ trách lead". */
  nhanSaleChinh?: string;
  /** Hint under the field, replacing the default one when nobody is chosen. */
  goiYTrong?: string;
  /** Tên của các id không nằm trong `options` (vd sale đã nghỉ, ghi từ trước). */
  tenDaBiet?: readonly NguoiBan[];
  error?: string;
  disabled?: boolean;
}

export function SaleBanChon({
  value,
  onChange,
  options,
  saleChinhId,
  nhanSaleChinh,
  goiYTrong,
  tenDaBiet = [],
  error,
  disabled,
}: Props) {
  const t = useT();
  const uid = useId();
  const nhan = (o: NguoiBan) => (o.nhom === 'pt' ? `${o.hoTen} · PT` : o.hoTen);
  const ten = (id: string) => {
    const o = options.find((x) => x.id === id) ?? tenDaBiet.find((x) => x.id === id);
    return o ? nhan(o) : id;
  };
  const conChon = options.filter((o) => !value.includes(o.id));
  const coTheThem = value.length < SALE_BAN_TOI_DA && conChon.length > 0;

  return (
    <FormField
      label={t('hopDong.saleBan.nhan')}
      htmlFor={`${uid}-them`}
      error={error}
      hint={
        value.length > 1
          ? t('hopDong.saleBan.chiaDeu', { so: value.length })
          : value.length === 0 && goiYTrong
            ? goiYTrong
            : t('hopDong.saleBan.goiY')
      }
    >
      <div className="flex flex-wrap items-center gap-1.5">
        {value.map((id) => {
          const goiY = id === saleChinhId;
          return (
            <span
              key={id}
              className="inline-flex items-center gap-1 rounded-full border border-line bg-surface px-2.5 py-1 text-xs font-medium text-ink"
            >
              {ten(id)}
              {goiY ? (
                <span className="text-2xs font-normal text-muted">{nhanSaleChinh ?? t('hopDong.saleBan.phuTrachLead')}</span>
              ) : null}
              <button
                type="button"
                disabled={disabled}
                aria-label={t('hopDong.saleBan.go', { ten: ten(id) })}
                className="text-muted hover:text-bad"
                onClick={() => onChange(value.filter((x) => x !== id))}
              >
                <X className="h-3 w-3" aria-hidden />
              </button>
            </span>
          );
        })}
        {coTheThem ? (
          <span className="inline-flex items-center gap-1 text-xs text-brand-ink">
            <UserPlus className="h-3.5 w-3.5" aria-hidden />
            {/* Danh sách người → ô chọn có tìm (CHUAN_UI §3). Chọn xong ô tự trống lại để thêm người kế. */}
            <ChonMot
              id={`${uid}-them`}
              aria-label={t('hopDong.saleBan.them')}
              className="w-56"
              placeholder={value.length === 0 ? t('hopDong.saleBan.chon') : t('hopDong.saleBan.them')}
              giaTri={null}
              disabled={disabled}
              onChange={(v) => {
                if (v) onChange([...value, v]);
              }}
              muc={conChon.map((o) => ({ giaTri: o.id, nhan: nhan(o) }))}
            />
          </span>
        ) : null}
      </div>
    </FormField>
  );
}
