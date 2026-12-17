'use client';

import { useEffect, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Button, FormField, HopThoai, Pill, toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api/errors';
import { setDeskOperatorToken } from '@/lib/api/deskOperator';
import { fmtTime } from '@/lib/format';
import { useFocusLoiDau } from '@/lib/hooks/useFocusLoiDau';
import { keys } from '@/lib/query/keys';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { deskApi, type DeskRoster, type OnShift } from './api';

/* V87: top bar of a club's shared desk account. Shows who is on duty on this computer and lets the next
   receptionist take over with their own login at the start of their shift. Nobody on duty blocks nothing
   (rule of 15/12/2026) — the bar only says so. */

export function DeskOperatorBar() {
  const t = useT();
  const qc = useQueryClient();
  const reportError = useBaoLoiGhi();
  const [open, setOpen] = useState(false);
  const roster = useQuery({ queryKey: keys.desk.roster, queryFn: deskApi.roster, refetchInterval: 60_000 });
  const operator = roster.data?.operator ?? null;

  /* The backend no longer knows this computer's token (shift ended, or it was dropped): stop sending it. */
  useEffect(() => {
    if (roster.data && !roster.data.operator) setDeskOperatorToken(null);
  }, [roster.data]);

  const end = useMutation({
    mutationFn: deskApi.end,
    onSuccess: async () => {
      await qc.cancelQueries({ queryKey: keys.desk.roster });
      setDeskOperatorToken(null);
      qc.setQueryData<DeskRoster>(keys.desk.roster, (old) => (old ? { ...old, operator: null } : old));
      toast.ok(t('desk.ended'));
    },
    onError: reportError,
  });

  return (
    <div className="flex min-w-0 items-center gap-2">
      {/* Phone: no room for the pill — the button carries the name instead. */}
      {operator ? (
        <Pill tone="ok" className="max-w-80 truncate whitespace-nowrap max-xl:max-w-64 max-md:hidden">
          {t('desk.onDuty', { name: operator.name })} · {t('desk.until', { time: fmtTime(operator.until) })}
        </Pill>
      ) : roster.data ? (
        <Pill tone="warn" className="shrink-0 whitespace-nowrap max-md:hidden">
          {t('desk.nobody')}
        </Pill>
      ) : null}
      <Button
        size="sm"
        variant={operator ? 'ghost' : 'primary'}
        className="min-w-0 shrink-0 whitespace-nowrap max-md:max-w-36 max-md:shrink"
        onClick={() => setOpen(true)}
      >
        <span className="max-md:hidden">{operator ? t('desk.change') : t('desk.takeOver')}</span>
        <span className="truncate md:hidden">{operator ? operator.name : t('desk.takeOver')}</span>
      </Button>

      <HopThoai
        open={open}
        onOpenChange={setOpen}
        title={t('desk.takeOverTitle')}
        description={roster.data ? t('desk.takeOverHint', { club: roster.data.locationName }) : undefined}
        focusODau
      >
        {open ? (
          <>
            {operator ? (
              <div className="mb-4 flex flex-wrap items-center justify-between gap-2 rounded-md border border-line p-3 text-sm">
                <span>
                  {t('desk.onDuty', { name: operator.name })} · {t('desk.until', { time: fmtTime(operator.until) })}
                </span>
                <Button
                  size="sm"
                  variant="ghost"
                  disabled={end.isPending}
                  onClick={() => end.mutate(undefined, { onSuccess: () => setOpen(false) })}
                >
                  {t('desk.end')}
                </Button>
              </div>
            ) : null}
            <TakeOverForm onShift={roster.data?.onShift ?? []} onDone={() => setOpen(false)} />
          </>
        ) : null}
      </HopThoai>
    </div>
  );
}

function TakeOverForm({ onShift, onDone }: { onShift: OnShift[]; onDone: () => void }) {
  const t = useT();
  const qc = useQueryClient();
  const formRef = useRef<HTMLFormElement>(null);
  const [login, setLogin] = useState('');
  const [password, setPassword] = useState('');

  const start = useMutation({
    mutationFn: () => deskApi.start(login.trim(), password),
    onSuccess: async (r) => {
      /* A roster request still in flight was sent with the old token — drop it before saving the new one. */
      await qc.cancelQueries({ queryKey: keys.desk.roster });
      setDeskOperatorToken(r.token);
      qc.setQueryData<DeskRoster>(keys.desk.roster, (old) => (old ? { ...old, operator: r.operator } : old));
      toast.ok(t('desk.started', { name: r.operator.name, time: fmtTime(r.operator.until) }));
      onDone();
    },
  });
  const loi = start.error instanceof ApiError ? start.error : null;
  const loiChung = start.error && !(loi && Object.keys(loi.fieldErrors).length > 0) ? start.error.message : null;
  useFocusLoiDau(formRef, loi);

  return (
    <form
      ref={formRef}
      className="space-y-4"
      onSubmit={(e) => {
        e.preventDefault();
        if (!login.trim() || !password || start.isPending) return;
        start.mutate();
      }}
    >
      <div className="space-y-1">
        <p className="text-xs font-semibold text-muted">{t('desk.onShiftNow')}</p>
        {onShift.length === 0 ? (
          <p className="text-sm text-muted">{t('desk.noShift')}</p>
        ) : (
          <ul className="space-y-1 text-sm">
            {onShift.map((s) => (
              <li key={`${s.employeeId}-${s.shiftStart}`} className="flex justify-between gap-3">
                <span className="truncate">{s.name}</span>
                <span className="shrink-0 text-muted">
                  {fmtTime(s.shiftStart)}–{fmtTime(s.shiftEnd)}
                </span>
              </li>
            ))}
          </ul>
        )}
      </div>

      {/* autoComplete off: this is a shared computer — the browser must not keep receptionists' passwords. */}
      <FormField label={t('desk.login')} htmlFor="desk-login" required error={loi?.fieldError('login')}>
        <input
          id="desk-login"
          className="field h-10 w-full max-xl:h-11"
          autoComplete="off"
          value={login}
          onChange={(e) => setLogin(e.target.value)}
          maxLength={254}
        />
      </FormField>
      <FormField label={t('desk.password')} htmlFor="desk-password" required error={loi?.fieldError('password')}>
        <input
          id="desk-password"
          className="field h-10 w-full max-xl:h-11"
          type="password"
          autoComplete="new-password"
          value={password}
          onChange={(e) => setPassword(e.target.value)}
          maxLength={128}
        />
      </FormField>

      {loiChung ? (
        <p className="rounded-md border border-line bg-pill-bad-bg p-3 text-sm text-pill-bad-fg" role="alert">
          {loiChung}
        </p>
      ) : null}

      <div className="flex justify-end gap-2 pt-2">
        <Button variant="ghost" onClick={onDone} disabled={start.isPending}>
          {t('action.huy')}
        </Button>
        <Button type="submit" disabled={!login.trim() || !password || start.isPending}>
          {t('desk.takeOver')}
        </Button>
      </div>
    </form>
  );
}
