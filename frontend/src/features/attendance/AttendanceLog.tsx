'use client';

import { useRef, useState } from 'react';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { Card, FormField, NgayInput, Pagination, Pill, QueryState, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { fmtDateTime, toIsoDate } from '@/lib/format';
import { useDebouncedValue } from '@/lib/hooks/useDebouncedValue';
import { keys } from '@/lib/query/keys';
import { attendanceApi } from './api';
import { PunchPhotoButton } from './PunchPhotoButton';

/* Attendance log of the selected club (Nhân viên › Chấm công): per person per day only two lines — the first
   scan of the day (in) and the last one (out), whatever the source. The scans in between are not listed; the raw
   device events stay in Cài đặt › Máy khuôn mặt for troubleshooting. */

export function AttendanceLog() {
  const t = useT();
  const { current } = useLocationScope();
  const locationId = current !== ALL_LOCATIONS ? current : undefined;
  const today = toIsoDate(new Date());
  const [from, setFrom] = useState(today);
  const [to, setTo] = useState(today);
  const [text, setText] = useState('');
  const search = useDebouncedValue(text.trim(), 300);
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(50);
  const box = useRef<HTMLDivElement>(null);
  const [lastSearch, setLastSearch] = useState(search);
  if (search !== lastSearch) {
    setLastSearch(search);
    setPage(1);
  }

  const q = useQuery({
    queryKey: keys.attendance.log(locationId ?? '', from, to, search, page, pageSize),
    queryFn: () => attendanceApi.log({ locationId: locationId as string, from, to, search, page, pageSize }),
    enabled: !!locationId,
    placeholderData: keepPreviousData,
  });

  if (!locationId) {
    return (
      <Card>
        <p className="text-sm text-muted">{t('attendance.pickClub')}</p>
      </Card>
    );
  }

  return (
    <Card className="space-y-3">
      <p className="text-xs text-muted">{t('attendance.log.hint')}</p>
      <div className="flex flex-wrap items-end gap-2">
        <FormField label={t('attendance.log.from')} htmlFor="att-log-from">
          <NgayInput
            id="att-log-from"
            className="field h-9 w-36 max-xl:h-10"
            value={from}
            onChange={(e) => {
              setFrom(e.target.value || today);
              setPage(1);
            }}
          />
        </FormField>
        <FormField label={t('attendance.log.to')} htmlFor="att-log-to">
          <NgayInput
            id="att-log-to"
            className="field h-9 w-36 max-xl:h-10"
            value={to}
            onChange={(e) => {
              setTo(e.target.value || today);
              setPage(1);
            }}
          />
        </FormField>
        <div className="min-w-48 flex-1">
          <FormField label={t('attendance.log.search')} htmlFor="att-log-q">
            <input id="att-log-q" type="search" className="field h-9 max-xl:h-10" value={text} onChange={(e) => setText(e.target.value)} />
          </FormField>
        </div>
      </div>

      <div ref={box}>
        <QueryState
          isLoading={q.isLoading}
          isError={q.isError}
          error={q.error}
          onRetry={() => void q.refetch()}
          isEmpty={(q.data?.items.length ?? 0) === 0}
          emptyText={t('attendance.log.empty')}
          kieu="bang"
        >
          <Table>
            <thead>
              <tr>
                <Th>{t('attendance.log.col.time')}</Th>
                <Th tieuDeThe>{t('attendance.col.employee')}</Th>
                <Th>{t('attendance.log.col.kind')}</Th>
                <Th>{t('attendance.log.col.source')}</Th>
                <Th>{t('attendance.log.col.note')}</Th>
                <Th />
              </tr>
            </thead>
            <tbody>
              {(q.data?.items ?? []).map((r) => (
                <tr key={`${r.punchId}-${r.kind}`}>
                  <Td className="whitespace-nowrap tabular-nums">{fmtDateTime(r.punchedAt)}</Td>
                  <Td>
                    <div className="font-medium">{r.fullName}</div>
                    {r.employeeCode ? <div className="text-xs text-muted">{r.employeeCode}</div> : null}
                  </Td>
                  <Td nhan={t('attendance.log.col.kind')}>
                    <Pill tone={r.kind === 'in' ? 'ok' : 'default'}>{t(`attendance.log.kind.${r.kind}`)}</Pill>
                  </Td>
                  <Td nhan={t('attendance.log.col.source')} className="text-sm">
                    {t(`attendance.source.${r.source}`)}
                    {r.distanceMeters != null ? (
                      <span className="text-xs text-muted"> · {t('attendance.distance', { m: r.distanceMeters })}</span>
                    ) : null}
                  </Td>
                  <Td nhan={t('attendance.log.col.note')}>
                    {r.lateMinutes ? <Pill tone="warn">{t('attendance.status.lateBy', { n: r.lateMinutes })}</Pill> : null}
                    {r.earlyLeaveMinutes ? (
                      <Pill tone="warn">{t('attendance.status.leftEarlyBy', { n: r.earlyLeaveMinutes })}</Pill>
                    ) : null}
                  </Td>
                  <Td align="right">
                    {r.hasPhoto ? <PunchPhotoButton punchId={r.punchId} load={attendanceApi.photo} /> : null}
                  </Td>
                </tr>
              ))}
            </tbody>
          </Table>
        </QueryState>
      </div>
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
    </Card>
  );
}
