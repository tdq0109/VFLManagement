'use client';

import { useMemo, useState } from 'react';
import { ChevronLeft, ChevronRight } from 'lucide-react';
import { Button, QueryState } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { addDays, fmtDate, mondayOf, toIsoDate } from '@/lib/format';
import { cn } from '@/lib/utils';
import { useLichPt } from './hooks';

/* S-13F: coach week grid inside the booking dialog. Each 30-minute cell is
   red (coach busy: PT session, class, consultation, leave, block),
   green (free for the whole chosen duration — click to pick the start time) or
   grey (outside club opening hours, outside the coach's shift on a day with shifts, or already past).
   The backend still re-checks every rule when booking. */

const FIRST_HOUR = 6;
const LAST_HOUR = 22;
const STEP_MIN = 30;
const STEP_MS = STEP_MIN * 60_000;
const SLOTS = ((LAST_HOUR - FIRST_HOUR) * 60) / STEP_MIN;
const DAY_KEYS = ['t2', 't3', 't4', 't5', 't6', 't7', 'cn'] as const;

type CellState = 'busy' | 'free' | 'short' | 'off';

const pad2 = (n: number) => String(n).padStart(2, '0');
/** Same "yyyy-MM-ddTHH:mm" local format as the start-time input. */
const toLocalInput = (d: Date) =>
  `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}T${pad2(d.getHours())}:${pad2(d.getMinutes())}`;

const overlaps = (ranges: [number, number][], from: number, to: number) => ranges.some(([a, b]) => a < to && b > from);

export function CoachWeekGrid({
  coachId,
  locationId,
  durationMinutes,
  value,
  onPick,
}: {
  coachId: string;
  locationId?: string;
  durationMinutes: number;
  /** Chosen start time, "yyyy-MM-ddTHH:mm". */
  value: string;
  onPick: (start: string) => void;
}) {
  const t = useT();
  const [weekStart, setWeekStart] = useState(() => mondayOf(value ? new Date(value) : new Date()));
  const q = useLichPt({
    tuNgay: toIsoDate(weekStart),
    denNgay: toIsoDate(addDays(weekStart, 6)),
    locationId,
    hlvId: coachId,
  });

  const grid = useMemo(() => {
    const data = q.data;
    if (!data) return null;
    const span = (a: string, b: string) => [Date.parse(a), Date.parse(b)] as [number, number];
    const busy = [
      ...data.buoi.filter((b) => b.hlvId === coachId && b.trangThai !== 'cancelled').map((b) => span(b.batDau, b.ketThuc)),
      ...data.ban.filter((k) => k.hlvId === coachId).map((k) => span(k.batDau, k.ketThuc)),
    ];
    const shifts = data.ca.filter((k) => k.hlvId === coachId).map((k) => span(k.batDau, k.ketThuc));
    /* "Now" = when the schedule was loaded (refreshed every 30 s), so render stays pure. */
    const now = q.dataUpdatedAt;
    const durationMs = durationMinutes * 60_000;

    return Array.from({ length: 7 }, (_, i) => addDays(weekStart, i)).map((day) => {
      const dayKey = toIsoDate(day);
      const dayStart = new Date(day.getFullYear(), day.getMonth(), day.getDate()).getTime();
      const dayEnd = dayStart + 86_400_000;
      const hours = locationId ? data.openingHours?.find((g) => g.locationId === locationId && g.date === dayKey) : undefined;
      const open: [number, number] | null = !hours
        ? null
        : hours.closed || !hours.opensAt || !hours.closesAt
          ? [0, 0]
          : span(hours.opensAt, hours.closesAt);
      const dayShifts = shifts.filter(([a]) => a >= dayStart && a < dayEnd);
      /* Bookable [from, to): inside opening hours and, when the coach has shifts that day, inside one shift. */
      const inside = (from: number, to: number) =>
        (!open || (from >= open[0] && to <= open[1])) &&
        (dayShifts.length === 0 || dayShifts.some(([a, b]) => from >= a && to <= b));

      const cells: { start: number; state: CellState }[] = [];
      for (let i = 0; i < SLOTS; i++) {
        const start = dayStart + (FIRST_HOUR * 60 + i * STEP_MIN) * 60_000;
        const end = start + STEP_MS;
        let state: CellState;
        if (start < now || !inside(start, end)) state = 'off';
        else if (overlaps(busy, start, end)) state = 'busy';
        else if (!inside(start, start + durationMs) || overlaps(busy, start, start + durationMs)) state = 'short';
        else state = 'free';
        cells.push({ start, state });
      }
      return { day, dayKey, closed: open !== null && open[0] === open[1], cells };
    });
  }, [q.data, q.dataUpdatedAt, coachId, locationId, durationMinutes, weekStart]);

  const label = (s: CellState) => t(`lichPt.tuan.o.${s}`);
  const time = (ms: number) => {
    const d = new Date(ms);
    return `${pad2(d.getHours())}:${pad2(d.getMinutes())}`;
  };

  return (
    <section className="space-y-2" aria-label={t('lichPt.tuan.tieuDe')}>
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-1">
          <Button type="button" size="icon" variant="ghost" aria-label={t('lichPt.tuan.truoc')} onClick={() => setWeekStart(addDays(weekStart, -7))}>
            <ChevronLeft className="h-4 w-4" aria-hidden />
          </Button>
          <span className="text-sm font-semibold tabular-nums text-ink">
            {fmtDate(weekStart)} – {fmtDate(addDays(weekStart, 6))}
          </span>
          <Button type="button" size="icon" variant="ghost" aria-label={t('lichPt.tuan.sau')} onClick={() => setWeekStart(addDays(weekStart, 7))}>
            <ChevronRight className="h-4 w-4" aria-hidden />
          </Button>
        </div>
        <ul className="flex flex-wrap gap-3 text-xs text-muted">
          <li className="flex items-center gap-1">
            <span aria-hidden className="h-3 w-3 rounded-sm border border-ok bg-pill-ok-bg" />
            {label('free')}
          </li>
          <li className="flex items-center gap-1">
            <span aria-hidden className="h-3 w-3 rounded-sm border border-bad bg-pill-bad-bg" />
            {label('busy')}
          </li>
          <li className="flex items-center gap-1">
            <span aria-hidden className="h-3 w-3 rounded-sm bg-pill-muted-bg" />
            {label('off')}
          </li>
        </ul>
      </div>

      <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
        {grid ? (
          <div className="max-h-80 overflow-auto rounded-control border border-line">
            <div className="grid min-w-[19rem] grid-cols-[2.5rem_repeat(7,minmax(0,1fr))]">
              <div className="sticky top-0 z-10 border-b border-line bg-surface" />
              {grid.map((d, i) => (
                <div key={d.dayKey} className="sticky top-0 z-10 border-b border-l border-line bg-surface px-1 py-1 text-center text-xs">
                  <span className="block font-semibold uppercase text-muted">{t(`lichPt.thu.${DAY_KEYS[i]}`)}</span>
                  <span className="tabular-nums text-ink">
                    {pad2(d.day.getDate())}/{pad2(d.day.getMonth() + 1)}
                  </span>
                  {d.closed ? <span className="block text-muted">{t('lichPt.lich.clbNghi')}</span> : null}
                </div>
              ))}
              {Array.from({ length: SLOTS }, (_, row) => (
                <Row key={row} row={row} grid={grid} value={value} durationMinutes={durationMinutes} label={label} time={time} onPick={onPick} />
              ))}
            </div>
          </div>
        ) : null}
      </QueryState>
    </section>
  );
}

function Row({
  row,
  grid,
  value,
  durationMinutes,
  label,
  time,
  onPick,
}: {
  row: number;
  grid: { dayKey: string; cells: { start: number; state: CellState }[] }[];
  value: string;
  durationMinutes: number;
  label: (s: CellState) => string;
  time: (ms: number) => string;
  onPick: (start: string) => void;
}) {
  const first = grid[0]?.cells[row];
  /* The chosen session [start, start + duration) is highlighted across its cells. */
  const picked = value ? new Date(value).getTime() : NaN;
  const onHour = row % 2 === 0;
  return (
    <>
      <div className={cn('pr-1 text-right text-xs tabular-nums text-muted', onHour && 'border-t border-line')}>
        {onHour && first ? time(first.start) : ''}
      </div>
      {grid.map((d) => {
        const c = d.cells[row];
        if (!c) return null;
        const start = toLocalInput(new Date(c.start));
        const chosen = start === value;
        const inSession = c.start >= picked && c.start < picked + durationMinutes * 60_000;
        return (
          <button
            key={d.dayKey}
            type="button"
            disabled={c.state !== 'free'}
            aria-pressed={chosen}
            aria-label={`${d.dayKey} ${time(c.start)}: ${label(c.state)}`}
            onClick={() => onPick(start)}
            className={cn(
              'h-6 border-l border-line max-xl:h-8',
              onHour && 'border-t',
              inSession
                ? 'bg-brand'
                : c.state === 'free'
                  ? 'bg-pill-ok-bg hover:bg-ok/30'
                  : c.state === 'short'
                    ? 'bg-pill-ok-bg/40'
                    : c.state === 'busy'
                      ? 'bg-pill-bad-bg'
                      : 'bg-pill-muted-bg',
              'focus-visible:relative focus-visible:ring-2 focus-visible:ring-brand',
              chosen && 'ring-2 ring-inset ring-brand-ink',
            )}
          />
        );
      })}
    </>
  );
}
