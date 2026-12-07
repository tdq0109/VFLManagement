'use client';

import { useRef, useState } from 'react';
import { Camera, CheckCircle2 } from 'lucide-react';
import { Button, Card, FormField, HopThoai, Pill } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { QuetQr } from '@/features/check-in/components/QuetQr';
import { ApiError } from '@/lib/api/errors';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { fmtTime } from '@/lib/format';
import { useDeskPunch } from './hooks';
import type { DeskPunchResult } from './types';

/* Staff punch at the front desk (UC-NS-08): the receptionist scans the employee's QR card with a USB reader
   (it types the code and presses Enter) or the camera, or types the employee code. Every punch goes to the
   shared log; the day's session takes the earliest punch as clock-in and the latest as clock-out. A second
   scan of the same person within 60 s is reported as already recorded. Reused by the kiosk (S-25). */

function newKey(): string {
  return typeof crypto !== 'undefined' && 'randomUUID' in crypto
    ? crypto.randomUUID()
    : `${Date.now()}-${Math.random().toString(36).slice(2)}`;
}

export function DeskPunch() {
  const t = useT();
  const { current } = useLocationScope();
  const locationId = current !== ALL_LOCATIONS ? current : undefined;
  const [code, setCode] = useState('');
  const [camera, setCamera] = useState(false);
  const [last, setLast] = useState<DeskPunchResult | null>(null);
  const input = useRef<HTMLInputElement>(null);
  const punch = useDeskPunch();
  const reportError = useBaoLoiGhi();
  const fieldError = punch.error instanceof ApiError ? punch.error.fieldError('code') : undefined;

  if (!locationId) {
    return (
      <Card>
        <p className="text-sm text-muted">{t('attendance.pickClub')}</p>
      </Card>
    );
  }

  function submit(value: string) {
    const c = value.trim();
    if (!c || punch.isPending || !locationId) return;
    punch.mutate(
      { locationId, code: c, source: 'qr', idempotencyKey: newKey() },
      {
        onSuccess: (r) => {
          setLast(r);
          setCode('');
          input.current?.focus();
        },
        onError: reportError,
      },
    );
  }

  return (
    <Card className="space-y-4">
      <div>
        <h2 className="text-sm font-semibold">{t('attendance.desk.title')}</h2>
        <p className="text-xs text-muted">{t('attendance.desk.hint')}</p>
      </div>
      <div className="flex flex-wrap items-end gap-2">
        <div className="min-w-56 flex-1">
          <FormField label={t('attendance.desk.code')} htmlFor="desk-punch-code" error={fieldError}>
            <input
              id="desk-punch-code"
              ref={input}
              className="field h-10 w-full max-xl:h-11"
              autoComplete="off"
              autoFocus
              value={code}
              onChange={(e) => setCode(e.target.value)}
              onKeyDown={(e) => {
                if (e.key !== 'Enter' || e.nativeEvent.isComposing || e.keyCode === 229) return;
                e.preventDefault();
                submit(code);
              }}
            />
          </FormField>
        </div>
        <Button onClick={() => submit(code)} disabled={punch.isPending || !code.trim()}>
          {t('attendance.desk.punch')}
        </Button>
        <Button variant="ghost" onClick={() => setCamera(true)}>
          <Camera className="h-4 w-4" aria-hidden />
          {t('attendance.desk.camera')}
        </Button>
      </div>

      {last ? (
        <div className="flex flex-wrap items-center gap-2 rounded-control bg-brand-soft px-3 py-2 text-sm" role="status">
          <CheckCircle2 className="h-4 w-4 text-ok" aria-hidden />
          <span className="font-medium">{last.fullName}</span>
          <span className="text-muted">{last.employeeCode}</span>
          <span>
            {last.duplicate
              ? t('attendance.desk.duplicate', { time: fmtTime(last.punchedAt) })
              : t('attendance.desk.done', { time: fmtTime(last.punchedAt) })}
          </span>
          {last.clockInAt ? (
            <Pill>
              {t('attendance.desk.session', {
                in: fmtTime(last.clockInAt),
                out: last.clockOutAt ? fmtTime(last.clockOutAt) : '—',
              })}
            </Pill>
          ) : null}
        </div>
      ) : null}

      <HopThoai open={camera} onOpenChange={setCamera} title={t('attendance.desk.camera')}>
        {camera ? (
          <QuetQr
            onKetQua={(value) => {
              setCamera(false);
              submit(value);
            }}
          />
        ) : null}
      </HopThoai>
    </Card>
  );
}
