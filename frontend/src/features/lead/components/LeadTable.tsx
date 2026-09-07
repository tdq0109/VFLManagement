'use client';

import { Pill, Table, Td, Th } from '@/components/ui';
import { initials } from '@/lib/format';
import { cn } from '@/lib/utils';
import { Clock, Phone, User } from 'lucide-react';
import type { Lead } from '../types';
import { GIAI_DOAN_LIST, NGUON_LABELS } from '../types';

interface Props {
  rows: Lead[];
  selectedIds: string[];
  onToggleSelect: (id: string) => void;
  onSelectAll: (selected: boolean) => void;
  onRowClick: (id: string) => void;
}

export function LeadTable({
  rows,
  selectedIds,
  onToggleSelect,
  onSelectAll,
  onRowClick,
}: Props) {
  const isAllSelected = rows.length > 0 && selectedIds.length === rows.length;

  return (
    <div className="rounded-card border border-line bg-surface shadow-card overflow-hidden">
      <Table>
        <thead>
          <tr className="bg-bg/60">
            <Th className="w-10">
              <input
                type="checkbox"
                aria-label="Chọn tất cả"
                checked={isAllSelected}
                onChange={(e) => onSelectAll(e.target.checked)}
                className="h-4 w-4 rounded border-line text-brand focus:ring-brand"
              />
            </Th>
            <Th>Họ và tên</Th>
            <Th>Nguồn</Th>
            <Th>Nhu cầu tập luyện</Th>
            <Th>Giai đoạn</Th>
            <Th>Mức ưu tiên</Th>
            <Th>Phụ trách</Th>
            <Th>Lịch hẹn kế tiếp</Th>
            <Th align="right">Thao tác</Th>
          </tr>
        </thead>
        <tbody>
          {rows.length === 0 ? (
            <tr>
              <Td colSpan={9} className="py-8 text-center text-muted">
                Không tìm thấy Lead nào phù hợp với bộ lọc
              </Td>
            </tr>
          ) : (
            rows.map((lead) => {
              const isSelected = selectedIds.includes(lead.id);
              const giaiDoan = GIAI_DOAN_LIST.find((g) => g.id === lead.giaiDoan);
              const nguon = NGUON_LABELS[lead.nguon];

              return (
                <tr
                  key={lead.id}
                  onClick={() => onRowClick(lead.id)}
                  className={cn(
                    'cursor-pointer transition hover:bg-brand-tint/50',
                    isSelected && 'bg-brand-soft/40',
                  )}
                >
                  <Td onClick={(e) => e.stopPropagation()}>
                    <input
                      type="checkbox"
                      aria-label={`Chọn ${lead.hoTen}`}
                      checked={isSelected}
                      onChange={() => onToggleSelect(lead.id)}
                      className="h-4 w-4 rounded border-line text-brand focus:ring-brand"
                    />
                  </Td>

                  <Td>
                    <div className="font-semibold text-ink">{lead.hoTen}</div>
                    <div className="flex items-center gap-1 text-xs text-muted">
                      <Phone className="h-3 w-3" />
                      <span>{lead.sdt}</span>
                    </div>
                  </Td>

                  <Td>
                    <span
                      className={cn(
                        'inline-flex items-center rounded border px-2 py-0.5 text-xs font-medium',
                        nguon.badgeClass,
                      )}
                    >
                      {nguon.label}
                    </span>
                  </Td>

                  <Td className="max-w-xs">
                    <p className="truncate text-xs text-ink">{lead.nhuCau}</p>
                    {lead.gioTapMongMuon ? (
                      <p className="text-[11px] text-muted truncate">{lead.gioTapMongMuon}</p>
                    ) : null}
                  </Td>

                  <Td>
                    <span
                      className={cn(
                        'inline-flex items-center gap-1.5 rounded-full px-2 py-0.5 text-xs font-medium',
                        giaiDoan?.pillBg,
                        giaiDoan?.pillFg,
                      )}
                    >
                      <span className={cn('h-1.5 w-1.5 rounded-full', giaiDoan?.badgeDot)} />
                      {giaiDoan?.label}
                    </span>
                  </Td>

                  <Td>
                    {lead.uuTien === 'nong' && (
                      <Pill tone="bad" className="text-[11px]">
                        Nóng
                      </Pill>
                    )}
                    {lead.uuTien === 'am' && (
                      <Pill tone="warn" className="text-[11px]">
                        Ấm
                      </Pill>
                    )}
                    {lead.uuTien === 'lanh' && (
                      <Pill tone="default" className="text-[11px]">
                        Lạnh
                      </Pill>
                    )}
                  </Td>

                  <Td>
                    {lead.nhanVienPhuTrachTen ? (
                      <div className="flex items-center gap-1.5">
                        <span className="grid h-6 w-6 place-items-center rounded-full bg-brand-soft text-[10px] font-bold text-brand-ink">
                          {initials(lead.nhanVienPhuTrachTen)}
                        </span>
                        <span className="text-xs text-ink">{lead.nhanVienPhuTrachTen}</span>
                      </div>
                    ) : (
                      <span className="inline-flex items-center gap-1 text-xs text-muted">
                        <User className="h-3 w-3" />
                        Chưa gán
                      </span>
                    )}
                  </Td>

                  <Td>
                    {lead.lichHenTiepTheo && !lead.lichHenTiepTheo.hoanThanh ? (
                      <div className="flex items-center gap-1 text-xs text-amber-700 font-medium">
                        <Clock className="h-3.5 w-3.5 shrink-0 text-amber-600" />
                        <span className="truncate max-w-[140px]">{lead.lichHenTiepTheo.noiDung}</span>
                      </div>
                    ) : (
                      <span className="text-xs text-muted">—</span>
                    )}
                  </Td>

                  <Td align="right">
                    <button
                      type="button"
                      onClick={(e) => {
                        e.stopPropagation();
                        onRowClick(lead.id);
                      }}
                      className="rounded px-2 py-1 text-xs font-medium text-brand hover:bg-brand-soft transition"
                    >
                      Chi tiết
                    </button>
                  </Td>
                </tr>
              );
            })
          )}
        </tbody>
      </Table>
    </div>
  );
}
