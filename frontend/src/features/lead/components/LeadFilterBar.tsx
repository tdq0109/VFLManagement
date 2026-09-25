'use client';

import { Columns3, List, Plus, Search, X } from 'lucide-react';
import { Button } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { cn } from '@/lib/utils';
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

  return (
    <div className="flex flex-wrap items-center gap-2">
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

      <LeadFilters value={value} onChange={onChange} danhMuc={danhMuc} sapXep={sapXep} onSapXep={onSapXep} anSale={anSale} />

      {coKhoangNgay ? (
        <KhoangNgayLoc
          tuNgay={value.tuNgay}
          denNgay={value.denNgay}
          onChange={(tuNgay, denNgay) => onChange({ ...value, tuNgay, denNgay })}
        />
      ) : null}

      {dangLoc ? (
        <Button variant="ghost" size="sm" className="h-9" onClick={() => onChange({ search: '' })}>
          <X className="h-3.5 w-3.5" aria-hidden />
          {t('lead.boLoc.xoaLoc')}
        </Button>
      ) : null}

      <div className="ml-auto flex items-center gap-2">
        <div role="group" aria-label={t('lead.xem.nhan')} className="flex rounded-control border border-line bg-surface p-0.5">
          {(
            [
              { id: 'bang', icon: List },
              { id: 'kanban', icon: Columns3 },
            ] as const
          ).map(({ id, icon: Icon }) => (
            <button
              key={id}
              type="button"
              aria-pressed={cheDoXem === id}
              onClick={() => onCheDoXem(id)}
              className={cn(
                'inline-flex h-8 items-center gap-1.5 rounded-[8px] px-2.5 text-xs font-semibold transition-colors',
                cheDoXem === id ? 'bg-brand text-white' : 'text-muted hover:text-ink',
              )}
            >
              <Icon className="h-3.5 w-3.5" aria-hidden />
              {t(`lead.xem.${id}`)}
            </button>
          ))}
        </div>
        <Button onClick={onThemLead} className="h-9">
          <Plus className="h-4 w-4" aria-hidden />
          {t('lead.them.nut')}
        </Button>
      </div>
    </div>
  );
}
