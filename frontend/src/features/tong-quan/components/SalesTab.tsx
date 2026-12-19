'use client';

import { useRef, useState } from 'react';
import { Button, Card, Drawer, Pagination, QueryState, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDateTime, money } from '@/lib/format';
import { useSales, useSellerLines, type Club, type SellerRow, type Team, type TeamTotal } from '../roleReport';
import type { Ky } from '../types';

/* Sales tab (bug log row 43) — the WB block of the club's sheet: club target / revenue / balance,
   then the Sale and PT tables. Clicking a name lists what that person was credited with. */

/** Share of target reached, one decimal; null when there is no target. */
function percent(revenue: number, target: number | null): string | null {
  if (!target) return null;
  return `${((revenue / target) * 100).toFixed(1).replace('.', ',')}%`;
}

export function SalesTab({ ky, locationId }: { ky: Ky; locationId: string | undefined }) {
  const t = useT();
  const q = useSales(ky, locationId);
  const [seller, setSeller] = useState<SellerRow | null>(null);

  return (
    <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
      {q.data ? (
        <div className="space-y-4">
          <ClubCard data={q.data.club} />
          {/* Backend returns only the viewer's team for a Sale / PT, both for a manager. */}
          {q.data.teams.map((total) => (
            <TeamTable
              key={total.team}
              team={total.team}
              rows={q.data.sellers.filter((r) => r.team === total.team)}
              total={total}
              onOpen={setSeller}
            />
          ))}
          <p className="text-xs text-muted">{t('roleReport.salesNote')}</p>
          <SellerDrawer seller={seller} ky={ky} locationId={locationId} onClose={() => setSeller(null)} />
        </div>
      ) : null}
    </QueryState>
  );
}

function ClubCard({ data }: { data: Club }) {
  const t = useT();
  const pct = percent(data.revenue, data.target);
  return (
    <Card className="space-y-3">
      <h2 className="text-sm font-bold text-ink">{t('roleReport.club')}</h2>
      <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
        <Figure label={t('roleReport.target')} value={data.target ? money(data.target) : '—'} />
        <Figure label={t('roleReport.revenue')} value={money(data.revenue)} sub={pct ?? undefined} />
        <Figure
          label={t('roleReport.balance')}
          value={data.target ? money(Math.max(0, data.target - data.revenue)) : '—'}
        />
        <Figure
          label={t('roleReport.newRenew')}
          value={t('roleReport.newRenewValue', {
            n: data.newCount,
            r: data.renewCount,
          })}
          sub={t('roleReport.newRenewMoney', {
            n: money(data.newRevenue),
            r: money(data.renewRevenue),
          })}
        />
      </div>
      <div className="flex flex-wrap gap-x-6 gap-y-1 border-t border-line pt-3 text-sm">
        {(
          [
            ['mbs', data.mbs],
            ['pt', data.pt],
            ['retail', data.retail],
            ['other', data.other],
          ] as const
        ).map(([k, v]) => (
          <span key={k}>
            <span className="text-muted">{t(`roleReport.category.${k}`)}: </span>
            <span className="font-semibold tabular-nums text-ink">{money(v)}</span>
          </span>
        ))}
        {data.unassigned !== 0 ? (
          <span>
            <span className="text-muted">{t('roleReport.unassigned')}: </span>
            <span className="font-semibold tabular-nums text-ink">{money(data.unassigned)}</span>
          </span>
        ) : null}
      </div>
      <div className="flex flex-wrap gap-x-6 gap-y-1 text-sm">
        {(
          [
            ['tien-mat', data.cash],
            ['chuyen-khoan', data.transfer],
            ['the', data.card],
            ['khac', data.otherMethod],
          ] as const
        ).map(([k, v]) =>
          v !== 0 ? (
            <span key={k}>
              <span className="text-muted">{t(`tongQuan.pt.${k}`)}: </span>
              <span className="font-semibold tabular-nums text-ink">{money(v)}</span>
            </span>
          ) : null,
        )}
      </div>
    </Card>
  );
}

function Figure({ label, value, sub }: { label: string; value: React.ReactNode; sub?: string }) {
  return (
    <div className="rounded-control border border-line px-3 py-2.5">
      <span className="block text-xs text-muted">{label}</span>
      <span className="block text-lg font-bold leading-tight tabular-nums text-ink">{value}</span>
      {sub ? <span className="block text-xs text-muted">{sub}</span> : null}
    </div>
  );
}

function TeamTable({
  team,
  rows,
  total,
  onOpen,
}: {
  team: Team;
  rows: SellerRow[];
  total: TeamTotal | undefined;
  onOpen: (r: SellerRow) => void;
}) {
  const t = useT();
  const pt = team === 'pt';
  const cols = pt ? 11 : 9;
  return (
    <Card className="space-y-3">
      <h2 className="text-sm font-bold text-ink">{t(`roleReport.team.${team}`)}</h2>
      <Table dinhCotDau>
        <thead>
          <tr>
            <Th tieuDeThe>{t('roleReport.col.person')}</Th>
            <Th align="right">{t('roleReport.target')}</Th>
            <Th align="right">{t('roleReport.revenue')}</Th>
            <Th align="right">%</Th>
            <Th align="right">{t('roleReport.balance')}</Th>
            <Th align="right">{t('roleReport.col.newCount')}</Th>
            <Th align="right">{t('roleReport.col.newRevenue')}</Th>
            <Th align="right">{t('roleReport.col.renewCount')}</Th>
            <Th align="right">{t('roleReport.col.renewRevenue')}</Th>
            {pt ? <Th align="right">{t('roleReport.col.trials')}</Th> : null}
            {pt ? <Th align="right">{t('roleReport.col.sessions')}</Th> : null}
          </tr>
        </thead>
        <tbody>
          {rows.length === 0 ? (
            <tr>
              <Td colSpan={cols} className="text-center text-muted">
                {t('roleReport.emptyTeam')}
              </Td>
            </tr>
          ) : (
            rows.map((r) => (
              <tr key={r.employeeId}>
                <Td>
                  <Button variant="link" className="h-auto p-0 text-left" onClick={() => onOpen(r)}>
                    {r.name}
                  </Button>
                </Td>
                <Td align="right" className="whitespace-nowrap">
                  {r.target ? money(r.target) : '—'}
                </Td>
                <Td align="right" className="whitespace-nowrap">
                  {money(r.revenue)}
                </Td>
                <Td align="right" className="whitespace-nowrap">
                  {percent(r.revenue, r.target) ?? '—'}
                </Td>
                <Td align="right" className="whitespace-nowrap">
                  {r.target ? money(Math.max(0, r.target - r.revenue)) : '—'}
                </Td>
                <Td align="right" className="whitespace-nowrap">
                  {r.newCount}
                </Td>
                <Td align="right" className="whitespace-nowrap">
                  {money(r.newRevenue)}
                </Td>
                <Td align="right" className="whitespace-nowrap">
                  {r.renewCount}
                </Td>
                <Td align="right" className="whitespace-nowrap">
                  {money(r.renewRevenue)}
                </Td>
                {pt ? (
                  <Td align="right" className="whitespace-nowrap">
                    {r.trials}
                  </Td>
                ) : null}
                {pt ? (
                  <Td align="right" className="whitespace-nowrap">
                    {r.sessions}
                  </Td>
                ) : null}
              </tr>
            ))
          )}
          {total && rows.length > 0 ? (
            <tr className="font-semibold">
              <Td>{t('roleReport.teamTotal')}</Td>
              <Td align="right" className="whitespace-nowrap">
                {total.target ? money(total.target) : '—'}
              </Td>
              <Td align="right" className="whitespace-nowrap">
                {money(total.revenue)}
              </Td>
              <Td align="right" className="whitespace-nowrap">
                {percent(total.revenue, total.target) ?? '—'}
              </Td>
              <Td align="right" className="whitespace-nowrap">
                {total.target ? money(Math.max(0, total.target - total.revenue)) : '—'}
              </Td>
              <Td align="right" className="whitespace-nowrap">
                {total.newCount}
              </Td>
              <Td align="right" className="whitespace-nowrap">
                {money(total.newRevenue)}
              </Td>
              <Td align="right" className="whitespace-nowrap">
                {total.renewCount}
              </Td>
              <Td align="right" className="whitespace-nowrap">
                {money(total.renewRevenue)}
              </Td>
              {pt ? (
                <Td align="right" className="whitespace-nowrap">
                  {total.trials}
                </Td>
              ) : null}
              {pt ? (
                <Td align="right" className="whitespace-nowrap">
                  {total.sessions}
                </Td>
              ) : null}
            </tr>
          ) : null}
        </tbody>
      </Table>
    </Card>
  );
}

function SellerDrawer({
  seller,
  ky,
  locationId,
  onClose,
}: {
  seller: SellerRow | null;
  ky: Ky;
  locationId: string | undefined;
  onClose: () => void;
}) {
  const t = useT();
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(20);
  const box = useRef<HTMLDivElement>(null);
  const q = useSellerLines(seller?.employeeId ?? null, ky, locationId, page, pageSize);

  return (
    <Drawer
      open={seller !== null}
      onOpenChange={(o) => {
        if (!o) {
          onClose();
          setPage(1);
        }
      }}
      title={seller?.name ?? ''}
      description={seller ? t('roleReport.sellerHint', { revenue: money(seller.revenue) }) : undefined}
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
                <Th>{t('roleReport.col.paidAt')}</Th>
                <Th tieuDeThe>{t('roleReport.col.customer')}</Th>
                <Th>{t('roleReport.col.item')}</Th>
                <Th>{t('roleReport.col.kind')}</Th>
                <Th align="right">{t('roleReport.col.collected')}</Th>
                <Th align="right">{t('roleReport.col.credited')}</Th>
              </tr>
            </thead>
            <tbody>
              {q.data?.items.map((r) => (
                <tr key={r.id}>
                  <Td>
                    <span className="block">{fmtDateTime(r.at)}</span>
                    <span className="block text-xs text-muted">{r.receiptNo}</span>
                  </Td>
                  <Td>
                    <span className="block font-semibold text-ink">{r.customerName ?? '—'}</span>
                    {r.customerCode ? <span className="block text-xs text-muted">{r.customerCode}</span> : null}
                  </Td>
                  <Td>{r.item}</Td>
                  <Td>{r.kind ? t(`roleReport.kind.${r.kind}`) : t(`roleReport.category.${r.category}`)}</Td>
                  <Td align="right" className="whitespace-nowrap">
                    {money(r.amount)}
                  </Td>
                  <Td align="right" className="whitespace-nowrap">
                    {money(r.credited)}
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
