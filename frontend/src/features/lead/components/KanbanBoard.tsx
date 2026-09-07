'use client';

import { useMemo } from 'react';
import { cn } from '@/lib/utils';
import { LeadCard } from './LeadCard';
import type { Lead, GiaiDoanLead } from '../types';
import { GIAI_DOAN_LIST } from '../types';

interface Props {
  leads: Lead[];
  onSelectLead: (id: string) => void;
  onQuickChuyenGiaiDoan: (leadId: string, nextGiaiDoan: GiaiDoanLead) => void;
}

export function KanbanBoard({ leads, onSelectLead, onQuickChuyenGiaiDoan }: Props) {
  const groupedLeads = useMemo(() => {
    const map: Record<GiaiDoanLead, Lead[]> = {
      moi: [],
      'dang-cham': [],
      'hen-trai-nghiem': [],
      'da-den': [],
      'bao-gia': [],
      'thanh-cong': [],
      'that-bai': [],
    };
    for (const l of leads) {
      if (map[l.giaiDoan]) {
        map[l.giaiDoan].push(l);
      }
    }
    return map;
  }, [leads]);

  return (
    <div className="flex gap-3 overflow-x-auto pb-4 pt-1">
      {GIAI_DOAN_LIST.map((stage) => {
        const stageLeads = groupedLeads[stage.id] || [];
        return (
          <div
            key={stage.id}
            className="flex w-72 shrink-0 flex-col rounded-card border border-line bg-surface/80 p-2.5 shadow-sm"
          >
            {/* Column Header */}
            <div className="mb-2.5 flex items-center justify-between border-b border-line/60 pb-2 px-1">
              <div className="flex items-center gap-2">
                <span className={cn('h-2.5 w-2.5 rounded-full', stage.badgeDot)} />
                <h3 className="text-xs font-bold uppercase tracking-wider text-ink">
                  {stage.label}
                </h3>
              </div>
              <span className="rounded-full bg-slate-100 px-2 py-0.5 text-xs font-semibold tabular-nums text-muted">
                {stageLeads.length}
              </span>
            </div>

            {/* Cards container */}
            <div className="flex flex-1 flex-col gap-2.5 overflow-y-auto max-h-[calc(100vh-280px)] pr-0.5">
              {stageLeads.length === 0 ? (
                <div className="flex flex-1 flex-col items-center justify-center rounded-control border border-dashed border-line/80 py-8 text-center text-xs text-muted">
                  Không có Lead nào
                </div>
              ) : (
                stageLeads.map((lead) => (
                  <LeadCard
                    key={lead.id}
                    lead={lead}
                    onClick={() => onSelectLead(lead.id)}
                    onQuickChuyenGiaiDoan={onQuickChuyenGiaiDoan}
                  />
                ))
              )}
            </div>
          </div>
        );
      })}
    </div>
  );
}
