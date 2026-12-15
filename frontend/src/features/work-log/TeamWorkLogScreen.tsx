'use client';

import { useMemo, useState } from 'react';
import { BellRing, RefreshCw } from 'lucide-react';
import { Button, Card, HopThoai, NgayInput, NhomChon, Pill, QueryState, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { fmtTime, toIsoDate } from '@/lib/format';
import { useRemind, useTeamWorkLog } from './hooks';
import type { TeamRow, WorkLogStatus } from './types';

/* Team work log (manager, HR_VIEW): everyone whose home club is the club selected in the app shell, on a day —
   who has submitted the log, who only has a draft, who wrote nothing, and who has overdue tasks. Tap a person to
   read the log; "Nhắc" reminds someone who has not submitted (in-app notification + push, once an hour). */

type Filter = 'all' | 'notSubmitted' | 'overdue';

const STATUS_TONE: Record<WorkLogStatus, 'default' | 'warn' | 'ok'> = { none: 'default', draft: 'warn', submitted: 'ok' };

export function TeamWorkLogScreen() {
  const t = useT();
  const { current } = useLocationScope();
  const branchId = current !== ALL_LOCATIONS ? current : undefined;
  const [date, setDate] = useState(() => toIsoDate(new Date()));
  const [filter, setFilter] = useState<Filter>('all');
  const [selected, setSelected] = useState<TeamRow | null>(null);
  const team = useTeamWorkLog(branchId, date);
  const remind = useRemind();

  const rows = useMemo(() => team.data?.rows ?? [], [team.data]);
  const count = useMemo(
    () => ({
      draft: rows.filter((r) => r.status === 'draft').length,
      none: rows.filter((r) => r.status === 'none').length,
      overdue: rows.filter((r) => r.overdueCount > 0).length,
    }),
    [rows],
  );
  const shown =
    filter === 'notSubmitted'
      ? rows.filter((r) => r.status !== 'submitted')
      : filter === 'overdue'
        ? rows.filter((r) => r.overdueCount > 0)
        : rows;

  if (!branchId) {
    return (
      <Card className="p-4">
        <p className="text-sm text-muted">{t('workLog.team.pickClub')}</p>
      </Card>
    );
  }

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-end gap-3">
        <label className="text-xs text-muted">
          {t('workLog.team.date')}
          <NgayInput
            className="field mt-1 h-9 w-36 max-xl:h-10"
            max={toIsoDate(new Date())}
            value={date}
            onChange={(e) => setDate(e.target.value || toIsoDate(new Date()))}
          />
        </label>
        <Button variant="ghost" size="sm" onClick={() => void team.refetch()} disabled={team.isFetching}>
          <RefreshCw className="h-4 w-4" aria-hidden />
          {t('workLog.team.refresh')}
        </Button>
      </div>

      {team.data ? (
        <div className="flex flex-wrap gap-2" aria-label={t('workLog.team.summary')}>
          <Pill tone="ok">{t('workLog.team.count.submitted', { n: team.data.submitted, total: rows.length })}</Pill>
          <Pill tone="warn">{t('workLog.team.count.draft', { n: count.draft })}</Pill>
          <Pill>{t('workLog.team.count.none', { n: count.none })}</Pill>
          <Pill tone="bad">{t('workLog.team.count.overdue', { n: count.overdue })}</Pill>
        </div>
      ) : null}

      <NhomChon
        aria-label={t('workLog.team.filter')}
        value={filter}
        onChange={setFilter}
        options={[
          { value: 'all', label: t('workLog.team.filterAll') },
          { value: 'notSubmitted', label: t('workLog.team.filterNotSubmitted') },
          { value: 'overdue', label: t('workLog.team.filterOverdue') },
        ]}
      />

      <Card className="p-0">
        <QueryState
          isLoading={team.isLoading}
          isError={team.isError}
          error={team.error}
          onRetry={() => void team.refetch()}
          isEmpty={shown.length === 0}
          emptyText={t('workLog.team.empty')}
          kieu="bang"
        >
          <Table>
            <thead>
              <tr>
                <Th tieuDeThe>{t('workLog.team.col.name')}</Th>
                <Th>{t('workLog.team.col.status')}</Th>
                <Th align="right">{t('workLog.team.col.overdue')}</Th>
                <Th align="right">{t('workLog.team.col.actions')}</Th>
              </tr>
            </thead>
            <tbody>
              {shown.map((r) => (
                <tr key={r.employeeId} className="hover:bg-brand-tint">
                  <Td>
                    <div className="font-medium text-ink">{r.fullName}</div>
                    {r.template ? <div className="text-xs text-muted">{t(`workLog.template.${r.template}`)}</div> : null}
                  </Td>
                  <Td>
                    <Pill tone={STATUS_TONE[r.status]}>{t(`workLog.status.${r.status}`)}</Pill>
                    {r.submittedAt ? (
                      <div className="mt-0.5 text-xs text-muted">{t('workLog.log.submittedAt', { time: fmtTime(r.submittedAt) })}</div>
                    ) : null}
                  </Td>
                  <Td align="right" className={r.overdueCount > 0 ? 'font-semibold text-bad' : 'text-muted'}>
                    {r.overdueCount}
                  </Td>
                  <Td align="right">
                    <div className="flex justify-end gap-2">
                      {r.status !== 'submitted' ? (
                        <Button
                          size="sm"
                          variant="subtle"
                          disabled={remind.isPending}
                          onClick={() => remind.mutate({ branchId, employeeId: r.employeeId, date })}
                        >
                          <BellRing className="h-4 w-4" aria-hidden />
                          {t('workLog.team.remind')}
                        </Button>
                      ) : null}
                      <Button size="sm" variant="ghost" disabled={!r.workDone && !r.supportNeeded} onClick={() => setSelected(r)}>
                        {t('workLog.team.read')}
                      </Button>
                    </div>
                  </Td>
                </tr>
              ))}
            </tbody>
          </Table>
        </QueryState>
      </Card>

      <HopThoai
        open={!!selected}
        onOpenChange={(open) => !open && setSelected(null)}
        title={t('workLog.team.logOf', { name: selected?.fullName ?? '' })}
        description={selected ? t(`workLog.status.${selected.status}`) : undefined}
      >
        {selected ? (
          <div className="space-y-4 text-sm">
            <section>
              <h3 className="font-semibold text-ink">{t('workLog.log.workDone')}</h3>
              <p className="mt-1 whitespace-pre-wrap text-ink">{selected.workDone ?? '—'}</p>
            </section>
            <section>
              <h3 className="font-semibold text-ink">{t('workLog.log.support')}</h3>
              <p className="mt-1 whitespace-pre-wrap text-ink">{selected.supportNeeded ?? '—'}</p>
            </section>
          </div>
        ) : null}
      </HopThoai>
    </div>
  );
}
