'use client';

import { Phone, User, Clock, ArrowRight } from 'lucide-react';
import { cn } from '@/lib/utils';
import { initials, money } from '@/lib/format';
import type { Lead, GiaiDoanLead } from '../types';
import { NGUON_LABELS } from '../types';

interface Props {
  lead: Lead;
  onClick: () => void;
  onQuickChuyenGiaiDoan?: (leadId: string, nextGiaiDoan: GiaiDoanLead) => void;
}

const NEXT_STAGE_MAP: Partial<Record<GiaiDoanLead, GiaiDoanLead>> = {
  moi: 'dang-cham',
  'dang-cham': 'hen-trai-nghiem',
  'hen-trai-nghiem': 'da-den',
  'da-den': 'bao-gia',
  'bao-gia': 'thanh-cong',
};

export function LeadCard({ lead, onClick, onQuickChuyenGiaiDoan }: Props) {
  const nguonConfig = NGUON_LABELS[lead.nguon];
  const nextStage = NEXT_STAGE_MAP[lead.giaiDoan];

  return (
    <div
      onClick={onClick}
      className={cn(
        'group relative cursor-pointer rounded-control border border-line bg-white p-3 shadow-sm transition hover:border-brand hover:shadow-md',
        lead.uuTien === 'nong' && 'border-l-4 border-l-rose-500',
        lead.uuTien === 'am' && 'border-l-4 border-l-amber-400',
        lead.uuTien === 'lanh' && 'border-l-4 border-l-slate-300',
      )}
    >
      <div className="flex items-start justify-between gap-2">
        <div className="min-w-0">
          <div className="flex items-center gap-1.5">
            <span className="font-semibold text-ink hover:text-brand-ink truncate">{lead.hoTen}</span>
            {lead.uuTien === 'nong' && (
              <span className="shrink-0 rounded bg-rose-100 px-1 py-0.2 text-[10px] font-bold text-rose-700">
                Nóng
              </span>
            )}
          </div>
          <div className="flex items-center gap-1 text-xs text-muted">
            <Phone className="h-3 w-3 shrink-0" />
            <span>{lead.sdt}</span>
          </div>
        </div>

        <span
          className={cn(
            'inline-flex shrink-0 items-center rounded border px-1.5 py-0.5 text-[10px] font-medium',
            nguonConfig.badgeClass,
          )}
        >
          {nguonConfig.label}
        </span>
      </div>

      <p className="mt-2 text-xs text-muted line-clamp-2 leading-relaxed bg-bg/50 p-1.5 rounded">
        {lead.nhuCau}
      </p>

      {lead.nganSachUocTinh ? (
        <div className="mt-2 text-xs text-brand-ink font-semibold tabular-nums">
          Dự kiến: {money(lead.nganSachUocTinh)}
        </div>
      ) : null}

      {lead.lichHenTiepTheo && !lead.lichHenTiepTheo.hoanThanh ? (
        <div className="mt-2 flex items-center gap-1.5 rounded bg-amber-50 px-2 py-1 text-[11px] font-medium text-amber-800">
          <Clock className="h-3.5 w-3.5 shrink-0 text-amber-600" />
          <span className="truncate">{lead.lichHenTiepTheo.noiDung}</span>
        </div>
      ) : null}

      <div className="mt-3 flex items-center justify-between border-t border-line/60 pt-2 text-xs">
        <div className="flex items-center gap-1.5">
          {lead.nhanVienPhuTrachTen ? (
            <>
              <span className="grid h-5 w-5 place-items-center rounded-full bg-brand-soft text-[10px] font-bold text-brand-ink">
                {initials(lead.nhanVienPhuTrachTen)}
              </span>
              <span className="text-muted text-[11px] truncate max-w-[80px]">
                {lead.nhanVienPhuTrachTen.split(' ').slice(-1)[0]}
              </span>
            </>
          ) : (
            <span className="inline-flex items-center gap-1 rounded bg-slate-100 px-1.5 py-0.5 text-[10px] text-slate-500">
              <User className="h-3 w-3" />
              Chưa gán
            </span>
          )}
        </div>

        {nextStage && onQuickChuyenGiaiDoan ? (
          <button
            type="button"
            title="Chuyển sang giai đoạn tiếp theo"
            onClick={(e) => {
              e.stopPropagation();
              onQuickChuyenGiaiDoan(lead.id, nextStage);
            }}
            className="flex items-center gap-0.5 rounded bg-brand-soft px-1.5 py-0.5 text-[11px] font-medium text-brand-ink hover:bg-brand hover:text-white transition"
          >
            <span>Đi tiếp</span>
            <ArrowRight className="h-3 w-3" />
          </button>
        ) : null}
      </div>
    </div>
  );
}
