'use client';

import { useState } from 'react';
import { RefreshCw } from 'lucide-react';
import { Button, Card, HopThoai, NgayInput, Pill, QueryState, Table, Td, Th } from '@/components/ui';
import type { PillProps } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { fmtTime, toIsoDate } from '@/lib/format';
import { attendanceApi } from './api';
import { useMonitor, usePunches } from './hooks';
import { PunchPhotoButton } from './PunchPhotoButton';
import { firstAndLast } from './firstLast';
import type { MonitorRow, MonitorStatus } from './types';

/* Shift monitor (UC-NS-27): the day's shifts at the club selected in the app shell — who is on time, late,
   left early, has not punched yet. Read-only: corrections belong to the timesheet (UC-NS-09). Sessions fold
   punches from every source (face device, desk QR / Face ID), one session per person per day. */

const STATUS_TONE: Record<MonitorStatus, PillProps['tone']> = {
  not_started: 'default',
  missing: 'bad',
  on_time: 'ok',
  late: 'warn',
  off_shift: 'default',
};

export function ShiftMonitor() {
  const t = useT();
  const { current } = useLocationScope();
  const locationId = current !== ALL_LOCATIONS ? current : undefined;
  const [date, setDate] = useState(() => toIsoDate(new Date()));
  const monitor = useMonitor(locationId, date);
  const [selected, setSelected] = useState<MonitorRow | null>(null);

  if (!locationId) {
    return (
      <Card>
        <p className="text-sm text-muted">{t('attendance.pickClub')}</p>
      </Card>
    );
  }

  const m = monitor.data;
  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-end gap-3">
        <label className="text-xs text-muted">
          {t('attendance.date')}
          <NgayInput
            className="field mt-1 h-9 w-36 max-xl:h-10"
            value={date}
            onChange={(e) => setDate(e.target.value || toIsoDate(new Date()))}
          />
        </label>
        <Button variant="ghost" size="sm" onClick={() => void monitor.refetch()} disabled={monitor.isFetching}>
          <RefreshCw className="h-4 w-4" aria-hidden />
          {t('attendance.refresh')}
        </Button>
      </div>

      <QueryState
        isLoading={monitor.isLoading}
        isError={monitor.isError}
        error={monitor.error}
        onRetry={() => void monitor.refetch()}
        isEmpty={!!m && m.onShift.length === 0 && m.offShift.length === 0}
        emptyText={t('attendance.empty')}
        kieu="bang"
      >
        {m ? (
          <>
            <div className="flex flex-wrap gap-2" aria-label={t('attendance.summary')}>
              <Pill>{t('attendance.count.total', { n: m.totalShifts })}</Pill>
              <Pill tone="ok">{t('attendance.count.onTime', { n: m.onTime })}</Pill>
              <Pill tone="warn">{t('attendance.count.late', { n: m.late })}</Pill>
              <Pill tone="warn">{t('attendance.count.leftEarly', { n: m.leftEarly })}</Pill>
              <Pill tone="bad">{t('attendance.count.missing', { n: m.missing })}</Pill>
              <Pill>{t('attendance.count.notStarted', { n: m.notStarted })}</Pill>
            </div>

            <Card className="space-y-2">
              <h2 className="text-sm font-semibold">{t('attendance.onShift')}</h2>
              <MonitorTable rows={m.onShift} withShift onPunches={setSelected} />
            </Card>

            {m.offShift.length > 0 ? (
              <Card className="space-y-2">
                <h2 className="text-sm font-semibold">{t('attendance.offShift')}</h2>
                <p className="text-xs text-muted">{t('attendance.offShiftHint')}</p>
                <MonitorTable rows={m.offShift} withShift={false} onPunches={setSelected} />
              </Card>
            ) : null}
          </>
        ) : null}
      </QueryState>

      <HopThoai
        open={!!selected}
        onOpenChange={(open) => !open && setSelected(null)}
        title={t('attendance.punchesTitle', { name: selected?.fullName ?? '' })}
      >
        {selected ? <PunchList locationId={locationId} employeeId={selected.employeeId} date={date} /> : null}
      </HopThoai>
    </div>
  );
}

function MonitorTable({
  rows,
  withShift,
  onPunches,
}: {
  rows: MonitorRow[];
  withShift: boolean;
  onPunches: (row: MonitorRow) => void;
}) {
  const t = useT();
  if (rows.length === 0) return <p className="text-sm text-muted">{t('attendance.noShifts')}</p>;
  return (
    <Table>
      <thead>
        <tr>
          <Th>{t('attendance.col.employee')}</Th>
          {withShift ? <Th>{t('attendance.col.shift')}</Th> : null}
          <Th>{t('attendance.col.clockIn')}</Th>
          <Th>{t('attendance.col.clockOut')}</Th>
          <Th>{t('attendance.col.status')}</Th>
          <Th align="right">{t('attendance.col.punches')}</Th>
        </tr>
      </thead>
      <tbody>
        {rows.map((r) => (
          <tr key={r.employeeId}>
            <Td>
              <div className="font-medium">{r.fullName}</div>
              <div className="text-xs text-muted">{r.employeeCode}</div>
            </Td>
            {withShift ? (
              <Td nhan={t('attendance.col.shift')}>
                {fmtTime(r.shiftStartAt)}–{fmtTime(r.shiftEndAt)}
              </Td>
            ) : null}
            <Td nhan={t('attendance.col.clockIn')}>{r.clockInAt ? fmtTime(r.clockInAt) : '—'}</Td>
            <Td nhan={t('attendance.col.clockOut')}>
              {r.clockOutAt ? fmtTime(r.clockOutAt) : r.missingClockOut ? (
                <Pill tone="warn">{t('attendance.missingClockOut')}</Pill>
              ) : (
                '—'
              )}
            </Td>
            <Td nhan={t('attendance.col.status')}>
              <div className="flex flex-wrap gap-1">
                <Pill tone={STATUS_TONE[r.status]}>
                  {r.status === 'late'
                    ? t('attendance.status.lateBy', { n: r.lateMinutes ?? 0 })
                    : t(`attendance.status.${r.status}`)}
                </Pill>
                {r.earlyLeaveMinutes ? (
                  <Pill tone="warn">{t('attendance.status.leftEarlyBy', { n: r.earlyLeaveMinutes })}</Pill>
                ) : null}
                {r.approvalStatus === 'pending' && r.sessionId ? (
                  <Pill>{t('attendance.status.pending')}</Pill>
                ) : null}
              </div>
            </Td>
            <Td align="right" nhan={t('attendance.col.punches')}>
              {r.sessionId ? (
                <Button variant="link" onClick={() => onPunches(r)}>
                  {t('attendance.punchCount', { n: r.punchCount ?? 0 })}
                </Button>
              ) : (
                '—'
              )}
            </Td>
          </tr>
        ))}
      </tbody>
    </Table>
  );
}

function PunchList({ locationId, employeeId, date }: { locationId: string; employeeId: string; date: string }) {
  const t = useT();
  const punches = usePunches(locationId, employeeId, date);
  return (
    <QueryState
      isLoading={punches.isLoading}
      isError={punches.isError}
      error={punches.error}
      onRetry={() => void punches.refetch()}
      isEmpty={(punches.data?.length ?? 0) === 0}
      emptyText={t('attendance.noPunches')}
    >
      <ul className="divide-y divide-line">
        {firstAndLast(punches.data ?? []).map(({ punch: p, kind }) => (
          <li key={p.id} className="flex items-center justify-between gap-3 py-2 text-sm">
            <Pill tone={kind === 'in' ? 'ok' : 'default'}>{t(`attendance.log.kind.${kind}`)}</Pill>
            <span className="font-medium">{fmtTime(p.punchedAt)}</span>
            <span className="text-muted">{t(`attendance.source.${p.source}`)}</span>
            <span className="text-xs text-muted">
              {p.locationName ?? ''}
              {p.distanceMeters != null ? ` · ${t('attendance.distance', { m: p.distanceMeters })}` : ''}
            </span>
            {p.hasPhoto ? <PunchPhotoButton punchId={p.id} load={attendanceApi.photo} /> : null}
          </li>
        ))}
      </ul>
    </QueryState>
  );
}
