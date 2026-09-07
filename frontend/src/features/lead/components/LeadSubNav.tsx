'use client';

import { ExternalLink } from 'lucide-react';
import { cn } from '@/lib/utils';

export type SubNavTab =
  | 'can-lam'
  | 'lead'
  | 'hoi-vien'
  | 'bao-cao'
  | 'cho-duyet'
  | 'sla-qua-han'
  | 'win-back'
  | 'lead-app-khoe';

interface Props {
  activeTab: SubNavTab;
  onSelectTab: (tab: SubNavTab) => void;
}

const TABS: { id: SubNavTab; label: string; badge?: string }[] = [
  { id: 'can-lam', label: 'Cần làm hôm nay', badge: '10023' },
  { id: 'lead', label: 'Lead' },
  { id: 'hoi-vien', label: 'Hội viên' },
  { id: 'bao-cao', label: 'Báo cáo' },
  { id: 'cho-duyet', label: 'Chờ duyệt' },
  { id: 'sla-qua-han', label: 'SLA quá hạn' },
  { id: 'win-back', label: 'Win-back', badge: '279' },
  { id: 'lead-app-khoe', label: 'Lead App Khoẻ' },
];

export function LeadSubNav({ activeTab, onSelectTab }: Props) {
  return (
    <div className="flex flex-wrap items-center justify-between gap-2 border-b border-line/70 pb-3 pt-1">
      <div className="flex flex-wrap items-center gap-1.5 overflow-x-auto text-xs">
        {TABS.map((tab) => {
          const isActive = activeTab === tab.id;
          return (
            <button
              key={tab.id}
              type="button"
              onClick={() => onSelectTab(tab.id)}
              className={cn(
                'inline-flex items-center gap-1.5 rounded-full px-3 py-1.5 text-xs font-medium transition border',
                isActive
                  ? 'bg-amber-400/90 text-stone-900 border-amber-400 font-semibold shadow-xs'
                  : 'bg-white text-muted border-line hover:border-amber-300 hover:text-ink',
              )}
            >
              <span>{tab.label}</span>
              {tab.badge ? (
                <span
                  className={cn(
                    'text-[10px] tabular-nums font-semibold',
                    tab.id === 'win-back' || tab.id === 'can-lam'
                      ? 'text-rose-600'
                      : 'text-muted',
                  )}
                >
                  {tab.badge}
                </span>
              ) : null}
            </button>
          );
        })}
      </div>

      <a
        href="#marketing-os"
        className="inline-flex items-center gap-1 text-xs text-muted hover:text-amber-700 transition"
      >
        <span>Marketing OS</span>
        <ExternalLink className="h-3 w-3" />
      </a>
    </div>
  );
}
