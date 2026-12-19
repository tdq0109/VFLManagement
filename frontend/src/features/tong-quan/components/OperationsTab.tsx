'use client';

import { useRef, useState } from 'react';
import { Drawer, Pagination, QueryState, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDate, fmtDateTime, fmtTime, money } from '@/lib/format';
import { useOperations, useOperationsDetail, type DetailRow, type OperationMetric } from '../roleReport';
import type { Ky } from '../types';

/* Operations tab (bug log row 42): one tile per figure of the club's day / period, each tile opens
   the list behind it. Revenue opens the Sales tab. */

type Col = 'at' | 'time' | 'until' | 'customer' | 'name' | 'item' | 'staff' | 'note' | 'quantity' | 'amount';

/** Columns of each list, in order. */
const COLUMNS: Record<OperationMetric, Col[]> = {
  'new-members': ['at', 'customer', 'item', 'staff', 'note', 'amount'],
  renewals: ['at', 'customer', 'item', 'staff', 'note', 'amount'],
  freezes: ['at', 'until', 'customer', 'item', 'note'],
  extensions: ['at', 'until', 'customer', 'item', 'note'],
  'active-members': ['customer', 'item', 'until'],
  expiring: ['at', 'customer', 'item', 'note'],
  'check-ins': ['time', 'customer'],
  'group-classes': ['time', 'name', 'staff', 'quantity'],
  visits: ['time', 'customer', 'item', 'staff', 'note'],
  'trials-fo': ['time', 'customer', 'item', 'staff'],
  'trials-fa': ['time', 'customer', 'item', 'staff'],
  'pt-shows': ['time', 'customer', 'item', 'staff'],
};

/** Metrics whose `note` is a code to translate. */
const NOTE_CODES: Partial<Record<OperationMetric, string>> = {
  visits: 'roleReport.visitOutcome',
  expiring: 'roleReport.membershipStatus',
};

export function OperationsTab({
  ky,
  locationId,
  onOpenSales,
}: {
  ky: Ky;
  locationId: string | undefined;
  onOpenSales: () => void;
}) {
  const t = useT();
  const q = useOperations(ky, locationId);
  const [open, setOpen] = useState<OperationMetric | null>(null);

  return (
    <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
      {q.data ? (
        <div className="space-y-3">
          <div className="grid grid-cols-2 gap-3 md:grid-cols-3 xl:grid-cols-4">
            {q.data.metrics.map((m) => (
              <Tile
                key={m.code}
                label={t(`roleReport.metric.${m.code}`)}
                value={m.count}
                sub={
                  m.code === 'group-classes'
                    ? t('roleReport.attendeesTotal', { n: m.quantity })
                    : m.code === 'active-members'
                      ? t('roleReport.rightNow')
                      : undefined
                }
                onClick={() => setOpen(m.code)}
              />
            ))}
            {q.data.revenue !== null ? (
              <Tile
                label={t('roleReport.metric.revenue')}
                value={money(q.data.revenue)}
                sub={t('roleReport.revenueBasis')}
                onClick={onOpenSales}
              />
            ) : null}
          </div>
          <p className="text-xs text-muted">{t('roleReport.operationsNote')}</p>
          <DetailDrawer metric={open} ky={ky} locationId={locationId} onClose={() => setOpen(null)} />
        </div>
      ) : null}
    </QueryState>
  );
}

/** A figure that opens its list. A multi-line clickable card (CHUAN_UI §3 exception). */
function Tile({
  label,
  value,
  sub,
  onClick,
}: {
  label: string;
  value: React.ReactNode;
  sub?: string;
  onClick: () => void;
}) {
  return (
    <button
      type="button"
      onClick={onClick}
      className="block w-full rounded-card border border-line bg-surface px-3 py-2.5 text-left transition-colors hover:bg-brand-tint focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand max-xl:py-3"
    >
      <span className="block text-xs text-muted">{label}</span>
      <span className="block text-xl font-bold leading-tight tabular-nums text-ink">{value}</span>
      {sub ? <span className="block text-xs text-muted">{sub}</span> : null}
    </button>
  );
}

function DetailDrawer({
  metric,
  ky,
  locationId,
  onClose,
}: {
  metric: OperationMetric | null;
  ky: Ky;
  locationId: string | undefined;
  onClose: () => void;
}) {
  const t = useT();
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(20);
  const box = useRef<HTMLDivElement>(null);
  const q = useOperationsDetail(metric, ky, locationId, page, pageSize);
  const cols = metric ? COLUMNS[metric] : [];

  function cell(r: DetailRow, c: Col): React.ReactNode {
    switch (c) {
      case 'at':
        return metric === 'new-members' || metric === 'renewals' ? fmtDateTime(r.at) : fmtDate(r.at);
      case 'time':
        return fmtDateTime(r.at);
      case 'until':
        return fmtDate(r.until);
      case 'customer':
        return (
          <>
            <span className="block font-semibold text-ink">{r.name ?? '—'}</span>
            {r.customerCode ? <span className="block text-xs text-muted">{r.customerCode}</span> : null}
          </>
        );
      case 'name':
        return (
          <>
            <span className="block font-semibold text-ink">{r.name}</span>
            {r.until ? (
              <span className="block text-xs text-muted">
                {fmtTime(r.at)}–{fmtTime(r.until)}
              </span>
            ) : null}
          </>
        );
      case 'note': {
        const ns = metric ? NOTE_CODES[metric] : undefined;
        if (!r.note) return '—';
        return ns ? t(`${ns}.${r.note}`) : r.note;
      }
      case 'quantity':
        return r.quantity ?? 0;
      case 'amount':
        return r.amount === null ? '—' : money(r.amount);
      default:
        return r[c] ?? '—';
    }
  }

  return (
    <Drawer
      open={metric !== null}
      onOpenChange={(o) => {
        if (!o) {
          onClose();
          setPage(1);
        }
      }}
      title={metric ? t(`roleReport.metric.${metric}`) : ''}
      description={metric ? t(`roleReport.metricHint.${metric}`) : undefined}
      size="xl"
    >
      <div ref={box} className="space-y-3">
        <QueryState
          kieu="bang"
          isLoading={q.isLoading}
          isError={q.isError}
          error={q.error}
          onRetry={() => void q.refetch()}
          isEmpty={q.data?.items.length === 0}
          emptyText={t('roleReport.emptyList')}
        >
          <Table>
            <thead>
              <tr>
                {cols.map((c) => (
                  <Th
                    key={c}
                    align={c === 'amount' || c === 'quantity' ? 'right' : 'left'}
                    tieuDeThe={c === 'customer' || c === 'name'}
                  >
                    {t(`roleReport.col.${metric}.${c}`)}
                  </Th>
                ))}
              </tr>
            </thead>
            <tbody>
              {q.data?.items.map((r) => (
                <tr key={r.id}>
                  {cols.map((c) => (
                    <Td
                      key={c}
                      align={c === 'amount' || c === 'quantity' ? 'right' : 'left'}
                      className={c === 'amount' ? 'whitespace-nowrap' : undefined}
                    >
                      {cell(r, c)}
                    </Td>
                  ))}
                </tr>
              ))}
            </tbody>
          </Table>
        </QueryState>
        {q.data ? (
          <Pagination
            page={q.data.page}
            pageCount={q.data.totalPages}
            onPageChange={setPage}
            tongSo={q.data.total}
            kichThuoc={pageSize}
            onKichThuoc={(n) => {
              setPageSize(n);
              setPage(1);
            }}
            cuonToi={box}
          />
        ) : null}
      </div>
    </Drawer>
  );
}
