'use client';

import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Button, Card, FormField, HopThoai, NgayInput, NhomChon, Pill, QueryState, Table, Td, Th, toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { ApiError } from '@/lib/api';
import { fmtDate, money, toIsoDate } from '@/lib/format';
import { keys } from '@/lib/query/keys';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { hrSettingsApi } from './api';
import type { HrParameter } from './types';

/* HR parameters (UC-NS-05): leave rules, attendance window, payroll thresholds. Each save is a new version with
   a start date from today on (closed periods keep their values), company-wide or for the club selected in the
   app shell. A club value overrides the company value; without either the SRS default applies. */

type Scope = 'company' | 'club';

export function HrParametersPanel() {
  const t = useT();
  const { current } = useLocationScope();
  const club = current !== ALL_LOCATIONS ? current : undefined;
  const [scope, setScope] = useState<Scope>('company');
  const locationId = scope === 'club' ? club : undefined;
  const q = useQuery({
    queryKey: keys.hrParameters(locationId ?? 'company'),
    queryFn: () => hrSettingsApi.list(locationId),
  });
  const [editing, setEditing] = useState<HrParameter | null>(null);

  return (
    <Card className="space-y-3 xl:col-span-2">
      <div className="flex flex-wrap items-start justify-between gap-2">
        <div>
          <h3 className="text-sm font-bold text-ink">{t('hrSettings.title')}</h3>
          <p className="text-xs text-muted">{t('hrSettings.hint')}</p>
        </div>
        {club ? (
          <NhomChon
            aria-label={t('hrSettings.scope')}
            value={scope}
            onChange={setScope}
            options={[
              { value: 'company', label: t('hrSettings.scopeCompany') },
              { value: 'club', label: t('hrSettings.scopeClub') },
            ]}
          />
        ) : null}
      </div>
      <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()} kieu="bang">
        <Table>
          <thead>
            <tr>
              <Th>{t('hrSettings.col.parameter')}</Th>
              <Th align="right">{t('hrSettings.col.value')}</Th>
              <Th>{t('hrSettings.col.since')}</Th>
              <Th>{t('hrSettings.col.next')}</Th>
              {q.data?.canEdit ? <Th /> : null}
            </tr>
          </thead>
          <tbody>
            {(q.data?.items ?? []).map((p) => (
              <tr key={p.key}>
                <Td>
                  <div className="font-medium">{t(`hrSettings.key.${p.key}`)}</div>
                  <div className="text-xs text-muted">{t(`hrSettings.group.${p.group}`)}</div>
                </Td>
                <Td align="right" nhan={t('hrSettings.col.value')} className="tabular-nums">
                  {formatValue(p.unit, p.value, t)}
                </Td>
                <Td nhan={t('hrSettings.col.since')}>
                  <Pill tone={p.source === 'default' ? 'default' : 'ok'}>{t(`hrSettings.source.${p.source}`)}</Pill>{' '}
                  {p.validFrom ? fmtDate(p.validFrom) : ''}
                </Td>
                <Td nhan={t('hrSettings.col.next')} className="text-xs">
                  {p.next ? t('hrSettings.nextValue', { value: formatValue(p.unit, p.next.value, t), date: fmtDate(p.next.validFrom) }) : '—'}
                </Td>
                {q.data?.canEdit ? (
                  <Td align="right">
                    <Button variant="link" onClick={() => setEditing(p)}>
                      {t('action.sua')}
                    </Button>
                  </Td>
                ) : null}
              </tr>
            ))}
          </tbody>
        </Table>
      </QueryState>
      {editing ? <EditParameter parameter={editing} locationId={locationId} onClose={() => setEditing(null)} /> : null}
    </Card>
  );
}

function formatValue(unit: HrParameter['unit'], v: number, t: (k: string, p?: Record<string, string | number>) => string) {
  switch (unit) {
    case 'vnd':
      return money(v);
    case 'ratio':
      return `${Math.round(v * 1000) / 10}%`;
    case 'weekday':
      return t(`hrSettings.weekday.${v}`);
    case 'minutes':
      return t('hrSettings.minutes', { n: v });
    default:
      return t('hrSettings.days', { n: v });
  }
}

function EditParameter({ parameter, locationId, onClose }: { parameter: HrParameter; locationId?: string; onClose: () => void }) {
  const t = useT();
  const qc = useQueryClient();
  const reportError = useBaoLoiGhi();
  const ratio = parameter.unit === 'ratio';
  const [value, setValue] = useState(String(ratio ? Math.round(parameter.value * 1000) / 10 : parameter.value));
  const [validFrom, setValidFrom] = useState(toIsoDate(new Date()));
  const m = useMutation({
    mutationFn: () => {
      const n = Number(value.replace(',', '.'));
      return hrSettingsApi.save({ key: parameter.key, value: ratio ? n / 100 : n, validFrom, locationId });
    },
    onSuccess: async () => {
      await qc.invalidateQueries({ queryKey: ['nhan-su', 'hr-parameters'] });
      toast.ok(t('hrSettings.saved'));
      onClose();
    },
    onError: reportError,
  });
  const error = m.error instanceof ApiError ? m.error : undefined;
  return (
    <HopThoai open onOpenChange={(o) => !o && onClose()} title={t(`hrSettings.key.${parameter.key}`)} focusODau>
      <form
        className="space-y-3"
        noValidate
        onSubmit={(e) => {
          e.preventDefault();
          m.mutate();
        }}
      >
        {parameter.unit === 'weekday' ? (
          <FormField label={t('hrSettings.newValue')} htmlFor="hp-value" error={error?.fieldError('value')} required>
            <select id="hp-value" className="field" value={value} onChange={(e) => setValue(e.target.value)}>
              {[1, 2, 3, 4, 5, 6, 7].map((d) => (
                <option key={d} value={d}>
                  {t(`hrSettings.weekday.${d}`)}
                </option>
              ))}
            </select>
          </FormField>
        ) : (
          <FormField
            label={t('hrSettings.newValue')}
            htmlFor="hp-value"
            error={error?.fieldError('value')}
            hint={t('hrSettings.range', {
              min: ratio ? parameter.min * 100 : parameter.min,
              max: ratio ? parameter.max * 100 : parameter.max,
              unit: t(`hrSettings.unit.${parameter.unit}`),
            })}
            required
          >
            <input id="hp-value" className="field" inputMode="decimal" value={value} onChange={(e) => setValue(e.target.value)} />
          </FormField>
        )}
        <FormField label={t('hrProfile.validFrom')} htmlFor="hp-from" error={error?.fieldError('validFrom')} hint={t('hrSettings.fromHint')}>
          <NgayInput id="hp-from" className="field" value={validFrom} onChange={(e) => setValidFrom(e.target.value)} />
        </FormField>
        <div className="flex justify-end gap-2 pt-2">
          <Button variant="ghost" onClick={onClose}>
            {t('action.huy')}
          </Button>
          <Button type="submit" disabled={m.isPending || value.trim() === ''}>
            {m.isPending ? t('state.dangLuu') : t('action.luu')}
          </Button>
        </div>
      </form>
    </HopThoai>
  );
}
