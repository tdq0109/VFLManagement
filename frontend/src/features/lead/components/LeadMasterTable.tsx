'use client';

import { useRef } from 'react';
import { UserPlus, X } from 'lucide-react';
import { Button, Pagination, QueryState } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import type { CheDoXem, LeadTomTat } from '../types';
import { KanbanBoard } from './KanbanBoard';
import { LeadTable } from './LeadTable';

/* Khung danh sách: thanh thao tác hàng loạt + Bảng hoặc Kanban + phân trang. */

interface Props {
  cheDoXem: CheDoXem;
  leads: LeadTomTat[];
  total: number;
  page: number;
  pageCount: number;
  onPage: (p: number) => void;
  /** Số dòng mỗi trang đang dùng + đổi số dòng (20/50/100). Không truyền thì ẩn ô chọn. */
  kichThuoc?: number;
  onKichThuoc?: (n: number) => void;
  isLoading: boolean;
  isError: boolean;
  error: unknown;
  onRetry: () => void;
  dangLoc: boolean;
  now: Date;
  hienClb: boolean;
  activeId: string | null;
  selectedIds: string[];
  onSelectedIds: (ids: string[]) => void;
  onOpen: (id: string) => void;
  /** Bỏ trống = không chia bài được (màn Việc của tôi): ẩn cột chọn và thanh
      thao tác hàng loạt. */
  onGiaoSale?: () => void;
}

export function LeadMasterTable(p: Props) {
  const t = useT();
  const soChon = p.selectedIds.length;
  const khung = useRef<HTMLDivElement>(null);

  function toggle(id: string) {
    p.onSelectedIds(p.selectedIds.includes(id) ? p.selectedIds.filter((x) => x !== id) : [...p.selectedIds, id]);
  }

  function toggleAll(checked: boolean) {
    const trenTrang = p.leads.map((l) => l.id);
    p.onSelectedIds(
      checked
        ? Array.from(new Set([...p.selectedIds, ...trenTrang]))
        : p.selectedIds.filter((x) => !trenTrang.includes(x)),
    );
  }

  return (
    <div ref={khung} className="overflow-hidden rounded-card border border-line bg-surface shadow-card">
      {p.cheDoXem === 'bang' && p.onGiaoSale && soChon > 0 ? (
        <div className="flex flex-wrap items-center gap-2 border-b border-line bg-brand-soft px-4 py-2 text-sm">
          <span className="font-semibold text-brand-ink">{t('lead.bang.daChon', { so: soChon })}</span>
          <Button size="sm" onClick={p.onGiaoSale}>
            <UserPlus className="h-3.5 w-3.5" aria-hidden />
            {t('lead.chiaBai.nut')}
          </Button>
          <Button size="sm" variant="ghost" onClick={() => p.onSelectedIds([])}>
            <X className="h-3.5 w-3.5" aria-hidden />
            {t('lead.bang.boChon')}
          </Button>
        </div>
      ) : null}

      <QueryState
        kieu="bang"
        isLoading={p.isLoading}
        isError={p.isError}
        error={p.error}
        onRetry={p.onRetry}
        isEmpty={p.leads.length === 0}
        emptyText={p.dangLoc ? t('lead.bang.khongKhop') : t('lead.bang.trong')}
      >
        {p.cheDoXem === 'bang' ? (
          <LeadTable
            leads={p.leads}
            now={p.now}
            selectedIds={p.selectedIds}
            activeId={p.activeId}
            hienClb={p.hienClb}
            onToggle={toggle}
            onToggleAll={toggleAll}
            onOpen={p.onOpen}
            chonNhieu={Boolean(p.onGiaoSale)}
          />
        ) : (
          <KanbanBoard leads={p.leads} now={p.now} activeId={p.activeId} hienClb={p.hienClb} onOpen={p.onOpen} />
        )}
      </QueryState>

      <div className="flex flex-wrap items-center justify-between gap-2 border-t border-line px-4 py-2 text-xs text-muted">
        <span>
          {p.cheDoXem === 'kanban' && p.total > p.leads.length
            ? t('lead.kanban.hienMotPhan', { so: p.leads.length, tong: p.total })
            : t('lead.bang.tong', { so: p.total })}
        </span>
        {p.cheDoXem === 'bang' ? (
          <Pagination
            page={p.page}
            pageCount={p.pageCount}
            onPageChange={p.onPage}
            tongSo={p.total}
            kichThuoc={p.kichThuoc}
            onKichThuoc={p.onKichThuoc}
            cuonToi={khung}
            className="text-xs"
          />
        ) : null}
      </div>
    </div>
  );
}
