'use client';

import { useRef } from 'react';
import { Star } from 'lucide-react';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { Card, ChonMot, NgayInput, Pagination, QueryState, Table, Td, Th } from '@/components/ui';
import { useTrangThaiUrl } from '@/lib/hooks/useTrangThaiUrl';
import { fmtDateTime } from '@/lib/format';
import { LichPtDau } from './chung';
import { useDanhMucPt, useRatings } from './hooks';

/* Member confirmations and ratings of PT sessions, given in the A One app.
   Club managers see every review in the clubs they manage; a coach sees only their own averages
   (never individual comments). The backend decides who sees what. */

/** URL filters; empty dates = the last 30 days (backend default). */
const FILTERS = { from: '', to: '', coachId: '' };

const AVERAGE = new Intl.NumberFormat('vi-VN', { minimumFractionDigits: 1, maximumFractionDigits: 1 });

/** Below this many confirmations an average reveals more about single members than about the coach. */
const FEW_REVIEWS = 5;

function Rating({ value, average }: { value: number | null; average?: boolean }) {
  const t = useT();
  if (value === null) return <span className="text-xs text-muted">{t('lichPt.ratings.noRating')}</span>;
  return (
    <span className="inline-flex items-center gap-1 whitespace-nowrap tabular-nums">
      <Star className="h-3.5 w-3.5 fill-current text-warn" aria-hidden />
      {average ? AVERAGE.format(value) : value}/5
    </span>
  );
}

export function RatingsScreen() {
  const t = useT();
  const { current } = useLocationScope();
  const locationId = current === ALL_LOCATIONS ? undefined : current;
  const list = useTrangThaiUrl({ phamVi: current, loc: FILTERS });
  const { from, to, coachId } = list.loc;
  const q = useRatings({
    locationId,
    coachId: coachId || undefined,
    from: from || undefined,
    to: to || undefined,
    page: list.trang,
    pageSize: list.kichThuoc,
  });
  const dm = useDanhMucPt(locationId);
  const frame = useRef<HTMLDivElement>(null);
  const report = q.data;
  const manager = Boolean(report?.canReadReviews);
  const coaches = report?.coaches ?? [];

  return (
    <div className="space-y-4">
      <LichPtDau tieuDe={t('lichPt.ratings.title')} moTa={t('lichPt.ratings.desc')} />

      <div className="flex flex-wrap items-end gap-2">
        <label className="text-xs text-muted">
          {t('lichPt.ratings.from')}
          <NgayInput
            className="field mt-1 h-9 w-36"
            value={from}
            max={to || undefined}
            onChange={(e) => list.doiLoc({ from: e.target.value })}
          />
        </label>
        <label className="text-xs text-muted">
          {t('lichPt.ratings.to')}
          <NgayInput
            className="field mt-1 h-9 w-36"
            value={to}
            min={from || undefined}
            onChange={(e) => list.doiLoc({ to: e.target.value })}
          />
        </label>
        {manager ? (
          <label className="text-xs text-muted">
            {t('lichPt.ratings.coach')}
            <ChonMot
              aria-label={t('lichPt.ratings.coach')}
              className="mt-1 w-56"
              placeholder={t('lichPt.ratings.allCoaches')}
              coTheXoa
              giaTri={coachId}
              onChange={(v) => list.doiLoc({ coachId: v ?? '' })}
              muc={(dm.data?.hlv ?? []).map((h) => ({ giaTri: h.id, nhan: h.hoTen }))}
            />
          </label>
        ) : null}
      </div>

      <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
        {report && !manager ? (
          <p className="text-sm text-muted">{t(coaches.length > 0 ? 'lichPt.ratings.ownOnly' : 'lichPt.ratings.noAccess')}</p>
        ) : null}

        <section className="space-y-2">
          <h2 className="text-base font-semibold text-ink">{t('lichPt.ratings.byCoach')}</h2>
          <Card className="p-0">
            {coaches.length === 0 ? (
              <p className="p-4 text-sm text-muted">{t('lichPt.ratings.empty')}</p>
            ) : (
              <Table>
                <thead>
                  <tr>
                    <Th>{t('lichPt.ratings.colCoach')}</Th>
                    <Th align="right">{t('lichPt.ratings.colConfirmed')}</Th>
                    <Th>{t('lichPt.ratings.colSession')}</Th>
                    <Th>{t('lichPt.ratings.colCoach')}</Th>
                  </tr>
                </thead>
                <tbody>
                  {coaches.map((c) => (
                    <tr key={c.coachId}>
                      <Td className="font-medium text-ink">{c.coachName}</Td>
                      <Td align="right" className="tabular-nums">
                        {c.confirmed}
                        {c.confirmed < FEW_REVIEWS ? (
                          <div className="text-xs text-muted">{t('lichPt.ratings.fewReviews')}</div>
                        ) : null}
                      </Td>
                      <Td>
                        <Rating value={c.averageSessionRating} average />
                      </Td>
                      <Td>
                        <Rating value={c.averageCoachRating} average />
                      </Td>
                    </tr>
                  ))}
                </tbody>
              </Table>
            )}
          </Card>
        </section>

        {manager && report ? (
          <section className="space-y-2">
            <h2 className="text-base font-semibold text-ink">{t('lichPt.ratings.reviews')}</h2>
            <div ref={frame}>
              <Card className="p-0">
                {report.reviews.items.length === 0 ? (
                  <p className="p-4 text-sm text-muted">{t('lichPt.ratings.empty')}</p>
                ) : (
                  <Table dinhTieuDe>
                    <thead>
                      <tr>
                        <Th>{t('lichPt.ratings.colSessionAt')}</Th>
                        <Th tieuDeThe>{t('lichPt.cot.khach')}</Th>
                        <Th>{t('lichPt.hlv')}</Th>
                        {!locationId ? <Th>{t('lichPt.cot.clb')}</Th> : null}
                        <Th>{t('lichPt.ratings.colSession')}</Th>
                        <Th>{t('lichPt.ratings.colCoach')}</Th>
                        <Th>{t('lichPt.ratings.colComment')}</Th>
                        <Th>{t('lichPt.ratings.colConfirmedAt')}</Th>
                      </tr>
                    </thead>
                    <tbody>
                      {report.reviews.items.map((r) => (
                        <tr key={r.bookingId}>
                          <Td className="whitespace-nowrap tabular-nums">{fmtDateTime(r.startsAt)}</Td>
                          <Td className="font-medium text-ink">{r.customerName}</Td>
                          <Td className="whitespace-nowrap">{r.coachName}</Td>
                          {!locationId ? <Td className="whitespace-nowrap">{r.locationName}</Td> : null}
                          <Td>
                            <Rating value={r.sessionRating} />
                          </Td>
                          <Td>
                            <Rating value={r.coachRating} />
                          </Td>
                          <Td className="min-w-[16rem] whitespace-pre-line text-sm">{r.comment ?? '—'}</Td>
                          <Td className="whitespace-nowrap text-sm tabular-nums text-muted">{fmtDateTime(r.confirmedAt)}</Td>
                        </tr>
                      ))}
                    </tbody>
                  </Table>
                )}
              </Card>
            </div>
            <Pagination
              page={report.reviews.page}
              pageCount={report.reviews.totalPages}
              onPageChange={list.doiTrang}
              tongSo={report.reviews.total}
              kichThuoc={list.kichThuoc}
              onKichThuoc={list.doiKichThuoc}
              cuonToi={frame}
            />
          </section>
        ) : null}
      </QueryState>
    </div>
  );
}
