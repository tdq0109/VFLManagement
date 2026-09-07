'use client';

import { cn } from '@/lib/utils';
import type { Lead } from '../types';

interface Props {
  leads: Lead[];
  selectedIds: string[];
  activeLeadId: string | null;
  onToggleSelect: (id: string) => void;
  onSelectAll: (checked: boolean) => void;
  onSelectLead: (lead: Lead) => void;
}

export function LeadMasterTable({
  leads,
  selectedIds,
  activeLeadId,
  onToggleSelect,
  onSelectAll,
  onSelectLead,
}: Props) {
  const isAllSelected = leads.length > 0 && selectedIds.length === leads.length;

  return (
    <div className="rounded-card border border-line bg-surface shadow-xs overflow-hidden">
      <div className="overflow-x-auto">
        <table className="w-full border-collapse text-left text-xs text-ink">
          <thead>
            <tr className="border-b border-line bg-slate-50/70 text-[11px] font-semibold uppercase tracking-wider text-muted">
              <th className="w-10 px-3 py-2.5">
                <input
                  type="checkbox"
                  aria-label="Chọn tất cả"
                  checked={isAllSelected}
                  onChange={(e) => onSelectAll(e.target.checked)}
                  className="h-3.5 w-3.5 rounded border-line text-amber-500 focus:ring-amber-400"
                />
              </th>
              <th className="px-3 py-2.5">KHÁCH HÀNG</th>
              <th className="px-3 py-2.5">SĐT</th>
              <th className="px-3 py-2.5">GIAI ĐOẠN</th>
              <th className="px-3 py-2.5">NGUỒN</th>
              <th className="px-3 py-2.5">VIỆC KẾ</th>
              <th className="px-3 py-2.5 text-center">ĐIỂM</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-line/60">
            {leads.length === 0 ? (
              <tr>
                <td colSpan={7} className="px-4 py-8 text-center text-muted">
                  Không có dữ liệu
                </td>
              </tr>
            ) : (
              leads.map((lead) => {
                const isSelected = selectedIds.includes(lead.id);
                const isActive = activeLeadId === lead.id;

                return (
                  <tr
                    key={lead.id}
                    onClick={() => onSelectLead(lead)}
                    className={cn(
                      'cursor-pointer transition-colors',
                      isActive
                        ? 'bg-amber-50/70 border-l-4 border-l-amber-500 font-medium'
                        : 'hover:bg-slate-50/80',
                    )}
                  >
                    <td className="w-10 px-3 py-3" onClick={(e) => e.stopPropagation()}>
                      <input
                        type="checkbox"
                        aria-label={`Chọn ${lead.hoTen}`}
                        checked={isSelected}
                        onChange={() => onToggleSelect(lead.id)}
                        className="h-3.5 w-3.5 rounded border-line text-amber-500 focus:ring-amber-400"
                      />
                    </td>

                    <td className="px-3 py-3">
                      <div className="font-bold text-ink">{lead.hoTen}</div>
                      {lead.email ? (
                        <div className="text-[11px] text-muted">{lead.email}</div>
                      ) : null}
                    </td>

                    <td className="px-3 py-3 text-muted tabular-nums">
                      {lead.sdt ? lead.sdt : '—'}
                    </td>

                    <td className="px-3 py-3 text-muted">
                      {lead.giaiDoanText ? lead.giaiDoanText : '—'}
                    </td>

                    <td className="px-3 py-3 text-ink font-medium">
                      {lead.nguonText ?? 'Khách vãng lai tại club'}
                    </td>

                    <td className="px-3 py-3 text-muted">
                      {lead.viecKe ?? '—'}
                    </td>

                    <td className="px-3 py-3 text-center text-muted">
                      {lead.diem ?? '—'}
                    </td>
                  </tr>
                );
              })
            )}
          </tbody>
        </table>
      </div>

      {/* Table Footer / Pagination */}
      <div className="flex items-center justify-end gap-3 border-t border-line/70 px-4 py-2 text-xs text-muted">
        <span>{leads.length} lead · trang 1/1</span>
        <div className="flex items-center gap-1">
          <button
            type="button"
            disabled
            className="px-2 py-0.5 text-muted/60 disabled:cursor-not-allowed hover:text-ink"
          >
            ‹ Trước
          </button>
          <button
            type="button"
            disabled
            className="px-2 py-0.5 text-muted/60 disabled:cursor-not-allowed hover:text-ink"
          >
            Sau ›
          </button>
        </div>
      </div>
    </div>
  );
}
