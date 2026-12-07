'use client';

import { useState } from 'react';
import { usePathname, useRouter, useSearchParams } from 'next/navigation';
import { useQuery } from '@tanstack/react-query';
import { Button, Card, NgayInput, Pill, QueryState, Table, Td, Th, ThanhTab } from '@/components/ui';
import type { PillProps } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDate, fmtTime, toIsoDate } from '@/lib/format';
import { keys } from '@/lib/query/keys';
import { DangKyOffThe, DonPhepThe, XepCaKhu } from '@/features/nhan-vien';
import { useHuyDon } from '@/features/nhan-vien/hooks/useNhanSuMutations';
import { PunchPhotoButton } from '@/features/attendance/PunchPhotoButton';
import { firstAndLast } from '@/features/attendance/firstLast';
import { myHrApi } from './api';
import { PhonePunch } from './PhonePunch';
import type { LeaveStatus } from './types';

/* "Của tôi" (S-08): for every account linked to an employee, no HR permission needed.
     Xin nghỉ & OFF   register next week's day off, request leave, see own requests and the annual balance;
                      the request goes to the direct manager of the primary position (BR-NS-02)
     Chấm công        punch in / out on my phone (selfie + GPS, within the club radius); own attendance of a
                      day: shift, session folded from every punch source, punches
     Lịch làm         own work schedule (same view as Lịch PT › Lịch làm của tôi)
   The tab is on the URL (?tab=). */

const TABS = ['leave', 'attendance', 'schedule'] as const;
type Tab = (typeof TABS)[number];

const STATUS_TONE: Record<LeaveStatus, PillProps['tone']> = {
  requested: 'warn',
  approved: 'ok',
  rejected: 'bad',
  cancelled: 'default',
};

export function MyHrScreen() {
  const t = useT();
  const router = useRouter();
  const pathname = usePathname();
  const params = useSearchParams();
  const fromUrl = params.get('tab');
  const tab: Tab = TABS.includes(fromUrl as Tab) ? (fromUrl as Tab) : 'leave';
  const choose = (x: Tab) => router.replace(x === 'leave' ? pathname : `${pathname}?tab=${x}`, { scroll: false });

  return (
    <div className="space-y-4">
      <ThanhTab
        aria-label={t('myHr.tabs')}
        value={tab}
        onChange={choose}
        items={TABS.map((x) => ({ id: x, label: t(`myHr.tab.${x}`) }))}
      />
      <div role="tabpanel">
        {tab === 'leave' ? <LeaveTab /> : null}
        {tab === 'attendance' ? <AttendanceTab /> : null}
        {tab === 'schedule' ? <XepCaKhu cheDo="ca-nhan" /> : null}
      </div>
    </div>
  );
}

function LeaveTab() {
  const t = useT();
  const q = useQuery({ queryKey: keys.my.leave, queryFn: () => myHrApi.leave() });
  const cancel = useHuyDon();
  return (
    <div className="space-y-4">
      <div className="grid gap-4 xl:grid-cols-2">
        <DangKyOffThe selfOnly />
        <DonPhepThe selfOnly />
      </div>
      <Card className="space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 className="text-sm font-semibold">{t('myHr.leave.mine')}</h2>
          {q.data ? (
            <div className="flex flex-wrap gap-1.5">
              <Pill tone="ok">
                {t('myHr.leave.balance', { remaining: q.data.balance.remaining, total: q.data.balance.annualDays })}
              </Pill>
              <Pill>{t('myHr.leave.comp', { n: q.data.balance.compDays })}</Pill>
            </div>
          ) : null}
        </div>
        <p className="text-xs text-muted">{t('myHr.leave.hint')}</p>
        <QueryState
          isLoading={q.isLoading}
          isError={q.isError}
          error={q.error}
          onRetry={() => void q.refetch()}
          isEmpty={(q.data?.items.length ?? 0) === 0}
          emptyText={t('myHr.leave.empty')}
          kieu="bang"
        >
          <Table>
            <thead>
              <tr>
                <Th>{t('myHr.leave.col.type')}</Th>
                <Th>{t('myHr.leave.col.dates')}</Th>
                <Th>{t('myHr.leave.col.status')}</Th>
                <Th>{t('myHr.leave.col.decision')}</Th>
                <Th />
              </tr>
            </thead>
            <tbody>
              {(q.data?.items ?? []).map((i) => (
                <tr key={i.id}>
                  <Td>
                    <div className="font-medium">{t(`myHr.leaveType.${i.type}`)}</div>
                    {i.reason ? <div className="text-xs text-muted">{i.reason}</div> : null}
                  </Td>
                  <Td nhan={t('myHr.leave.col.dates')} className="tabular-nums">
                    {i.from === i.to ? fmtDate(i.from) : `${fmtDate(i.from)} → ${fmtDate(i.to)}`}
                    {i.dayPart !== 'full' ? ` · ${t(`leave.dayPart.${i.dayPart}`)}` : ''} ·{' '}
                    {t('myHr.leave.days', { n: i.days.toLocaleString('vi-VN', { maximumFractionDigits: 1 }) })}
                  </Td>
                  <Td nhan={t('myHr.leave.col.status')}>
                    <Pill tone={STATUS_TONE[i.status]}>{t(`myHr.leaveStatus.${i.status}`)}</Pill>
                  </Td>
                  <Td nhan={t('myHr.leave.col.decision')} className="text-xs">
                    {i.decidedBy ? `${i.decidedBy}${i.decisionNote ? ` — ${i.decisionNote}` : ''}` : '—'}
                  </Td>
                  <Td align="right">
                    {i.canCancel ? (
                      <Button variant="link" disabled={cancel.isPending} onClick={() => cancel.mutate(i.id)}>
                        {t('myHr.leave.cancel')}
                      </Button>
                    ) : null}
                  </Td>
                </tr>
              ))}
            </tbody>
          </Table>
        </QueryState>
      </Card>
    </div>
  );
}

function AttendanceTab() {
  const t = useT();
  const [date, setDate] = useState(() => toIsoDate(new Date()));
  const q = useQuery({ queryKey: keys.my.attendance(date), queryFn: () => myHrApi.attendance(date) });
  const d = q.data;
  return (
    <div className="space-y-4">
      <PhonePunch />
      <Card className="space-y-3">
        <label className="text-xs text-muted">
          {t('attendance.date')}
          <NgayInput
            className="field mt-1 h-9 w-36 max-xl:h-10"
            value={date}
            onChange={(e) => setDate(e.target.value || toIsoDate(new Date()))}
          />
        </label>
        <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
          {d ? (
            <div className="space-y-3">
              <dl className="grid gap-3 text-sm sm:grid-cols-4">
                <div>
                  <dt className="text-xs text-muted">{t('attendance.col.shift')}</dt>
                  <dd>{d.shiftStartAt ? `${fmtTime(d.shiftStartAt)}–${fmtTime(d.shiftEndAt)}` : t('myHr.attendance.noShift')}</dd>
                </div>
                <div>
                  <dt className="text-xs text-muted">{t('attendance.col.clockIn')}</dt>
                  <dd>{d.clockInAt ? fmtTime(d.clockInAt) : '—'}</dd>
                </div>
                <div>
                  <dt className="text-xs text-muted">{t('attendance.col.clockOut')}</dt>
                  <dd>{d.clockOutAt ? fmtTime(d.clockOutAt) : '—'}</dd>
                </div>
                <div>
                  <dt className="text-xs text-muted">{t('attendance.col.status')}</dt>
                  <dd className="flex flex-wrap gap-1">
                    {d.lateMinutes ? <Pill tone="warn">{t('attendance.status.lateBy', { n: d.lateMinutes })}</Pill> : null}
                    {d.earlyLeaveMinutes ? (
                      <Pill tone="warn">{t('attendance.status.leftEarlyBy', { n: d.earlyLeaveMinutes })}</Pill>
                    ) : null}
                    {d.approvalStatus ? <Pill>{t(`myHr.approval.${d.approvalStatus}`)}</Pill> : '—'}
                  </dd>
                </div>
              </dl>
              <h3 className="text-xs font-semibold uppercase tracking-wide text-muted">{t('attendance.col.punches')}</h3>
              {d.punches.length ? (
                <ul className="divide-y divide-line rounded-card border border-line">
                  {firstAndLast(d.punches).map(({ punch: p, kind }) => (
                    <li key={p.id} className="flex items-center justify-between gap-3 px-3 py-2 text-sm">
                      <Pill tone={kind === 'in' ? 'ok' : 'default'}>{t(`attendance.log.kind.${kind}`)}</Pill>
                      <span className="font-medium tabular-nums">{fmtTime(p.punchedAt)}</span>
                      <span className="text-muted">{t(`attendance.source.${p.source}`)}</span>
                      <span className="text-xs text-muted">
                        {p.locationName ?? ''}
                        {p.distanceMeters != null ? ` · ${t('attendance.distance', { m: p.distanceMeters })}` : ''}
                      </span>
                      {p.hasPhoto ? <PunchPhotoButton punchId={p.id} load={myHrApi.photo} /> : null}
                    </li>
                  ))}
                </ul>
              ) : (
                <p className="text-sm text-muted">{t('myHr.attendance.noPunches')}</p>
              )}
            </div>
          ) : null}
        </QueryState>
      </Card>
    </div>
  );
}
