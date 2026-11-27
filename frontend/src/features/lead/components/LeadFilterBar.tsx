'use client';

import { Columns3, List, Plus, Search, X } from 'lucide-react';
import { Button, NhomChon, ThanhLoc } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import type { BoLocLead, CheDoXem, DanhMucLead, SapXepLead } from '../types';
import { KhoangNgayLoc } from './KhoangNgayLoc';
import { LeadFilters } from './LeadFilters';

/* Hàng công cụ: tìm kiếm, lọc phụ, đổi kiểu xem, nút thêm lead. */

interface Props {
  value: BoLocLead;
  onChange: (next: BoLocLead) => void;
  danhMuc?: DanhMucLead;
  sapXep: SapXepLead;
  onSapXep: (s: SapXepLead) => void;
  cheDoXem: CheDoXem;
  onCheDoXem: (c: CheDoXem) => void;
  onThemLead: () => void;
  /** Ẩn ô chọn sale (màn Việc của tôi). */
  anSale?: boolean;
  /** Hiện bộ chọn khoảng ngày tạo lead (màn Khách tiềm năng). */
  coKhoangNgay?: boolean;
}

export function LeadFilterBar({
  value,
  onChange,
  danhMuc,
  sapXep,
  onSapXep,
  cheDoXem,
  onCheDoXem,
  onThemLead,
  anSale,
  coKhoangNgay,
}: Props) {
  const t = useT();
  const dangLoc = Boolean(
    value.search || value.buoc || value.maNguon || value.saleId || value.locNhanh || value.tuNgay || value.denNgay,
  );

  const soDangLoc = [value.buoc, value.maNguon, value.saleId, value.locNhanh, value.tuNgay || value.denNgay].filter(Boolean).length;

  return (
    <ThanhLoc
      soDangLoc={soDangLoc}
      tim={
        <label className="relative min-w-[220px] flex-[2_1_260px]">
          <span className="sr-only">{t('lead.boLoc.timKiem')}</span>
          <Search className="pointer-events-none absolute left-2.5 top-1/2 h-4 w-4 -translate-y-1/2 text-muted" aria-hidden />
          <input
            type="search"
            value={value.search}
            onChange={(e) => onChange({ ...value, search: e.target.value })}
            placeholder={t('lead.boLoc.timKiemGoiY')}
            className="field h-9 py-1.5 pl-8 text-sm"
          />
        </label>
      }
      cuoi={
        <>
          {dangLoc ? (
            <Button variant="ghost" size="sm" className="h-9" onClick={() => onChange({ search: '' })}>
              <X className="h-3.5 w-3.5" aria-hidden />
              {t('lead.boLoc.xoaLoc')}
            </Button>
          ) : null}

          <div className="ml-auto flex items-center gap-2 max-md:w-full max-md:justify-between">
            <NhomChon
              aria-label={t('lead.xem.nhan')}
              value={cheDoXem}
              onChange={onCheDoXem}
              options={[
                { value: 'bang', label: t('lead.xem.bang'), icon: List },
                { value: 'kanban', label: t('lead.xem.kanban'), icon: Columns3 },
              ]}
              className="[&>button]:h-8"
            />
            <Button onClick={onThemLead} className="h-9">
              <Plus className="h-4 w-4" aria-hidden />
              {t('lead.them.nut')}
            </Button>
          </div>
        </>
      }
    >
      <LeadFilters value={value} onChange={onChange} danhMuc={danhMuc} sapXep={sapXep} onSapXep={onSapXep} anSale={anSale} />

      {coKhoangNgay ? (
        <KhoangNgayLoc
          tuNgay={value.tuNgay}
          denNgay={value.denNgay}
          onChange={(tuNgay, denNgay) => onChange({ ...value, tuNgay, denNgay })}
        />
      ) : null}
    </ThanhLoc>
  );
}
