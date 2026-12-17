'use client';

import Link from 'next/link';
import { useRef, useState } from 'react';
import { Button, HopThoai, Pagination, QueryState, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDate } from '@/lib/format';
import { useTrangThaiUrl } from '@/lib/hooks/useTrangThaiUrl';
import { hrefHopDong } from '@/features/hop-dong/duongDan';
import type { PendingStartApproval } from './api';
import { usePendingStartApprovals } from './hooks';
import { StartApprovalActions } from './StartApprovalActions';

/** Director's queue: contract lines whose start date is further out than allowed (bug log row 16). */
export function StartApprovalQueue() {
  const t = useT();
  const url = useTrangThaiUrl({ phamVi: 'duyet-ngay' });
  const q = usePendingStartApprovals(url.trang, url.kichThuoc);
  const frame = useRef<HTMLDivElement>(null);
  const [open, setOpen] = useState<PendingStartApproval | null>(null);
  const items = q.data?.items ?? [];

  return (
    <div ref={frame} className="space-y-3">
      <QueryState
        kieu="bang"
        isLoading={q.isLoading}
        isError={q.isError}
        error={q.error}
        isEmpty={items.length === 0}
        onRetry={() => void q.refetch()}
        emptyText={t('contractStart.queue.empty')}
      >
        <Table dinhTieuDe>
          <thead>
            <tr>
              <Th tieuDeThe>{t('contractStart.queue.customer')}</Th>
              <Th>{t('contractStart.queue.contract')}</Th>
              <Th>{t('contractStart.queue.package')}</Th>
              <Th>{t('contractStart.queue.signedAt')}</Th>
              <Th>{t('contractStart.queue.requestedStart')}</Th>
              <Th>{t('contractStart.queue.soldBy')}</Th>
              <Th>
                <span className="sr-only">{t('contractStart.queue.actions')}</span>
              </Th>
            </tr>
          </thead>
          <tbody>
            {items.map((r) => (
              <tr key={r.orderItemId}>
                <Td>
                  <div className="font-medium text-ink">{r.customerName ?? '—'}</div>
                  {r.customerPhone ? <div className="text-xs text-muted">{r.customerPhone}</div> : null}
                </Td>
                <Td>
                  {r.contractId ? (
                    <Link className="font-mono text-brand-ink hover:underline" href={hrefHopDong(r.contractId)}>
                      {r.contractNo ?? r.contractId}
                    </Link>
                  ) : (
                    '—'
                  )}
                  {r.branchName ? <div className="text-xs text-muted">{r.branchName}</div> : null}
                </Td>
                <Td>{r.productName ?? '—'}</Td>
                <Td>{r.signedAt ? fmtDate(r.signedAt) : t('contractStart.queue.notSigned')}</Td>
                <Td className="font-semibold">{r.requestedStart ? fmtDate(r.requestedStart) : '—'}</Td>
                <Td>{r.soldBy ?? '—'}</Td>
                <Td align="right">
                  <Button size="sm" onClick={() => setOpen(r)}>
                    {t('contractStart.queue.decide')}
                  </Button>
                </Td>
              </tr>
            ))}
          </tbody>
        </Table>
      </QueryState>
      {q.data ? (
        <Pagination
          page={q.data.page}
          pageCount={q.data.totalPages}
          onPageChange={url.doiTrang}
          tongSo={q.data.total}
          kichThuoc={url.kichThuoc}
          onKichThuoc={url.doiKichThuoc}
          cuonToi={frame}
        />
      ) : null}
      <HopThoai
        open={open !== null}
        onOpenChange={(o) => !o && setOpen(null)}
        title={t('contractStart.queue.decideTitle')}
        description={
          open
            ? t('contractStart.queue.decideDescription', {
                khach: open.customerName ?? '',
                ngay: open.requestedStart ? fmtDate(open.requestedStart) : '—',
              })
            : undefined
        }
      >
        {open ? <StartApprovalActions key={open.orderItemId} orderItemId={open.orderItemId} onDone={() => setOpen(null)} /> : null}
      </HopThoai>
    </div>
  );
}
