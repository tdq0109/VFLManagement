'use client';

import { useRef, useState } from 'react';
import { Plus } from 'lucide-react';
import { Button, FormField, HopThoai, MoneyInput, NgayInput, NhomChon, Pill, QueryState, Table, Td, Th, toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { fmtDate, money, toIsoDate } from '@/lib/format';
import { useEnterChuyenO } from '@/lib/hooks/useEnterChuyenO';
import { useFocusLoiDau } from '@/lib/hooks/useFocusLoiDau';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { useAddPayTerm, usePayTerms } from './hooks';
import { EMPLOYMENT_TYPES, type EmploymentType, type PayBasis, type PayTerm, type PtRateMode } from './types';

/* Pay terms (UC-NS-04): one row per effective date, newest first. Two pay bases, both paid by workdays
   (BR-NS-04): fixed salary (monthly amount) and per-workday pay (amount per workday). Teaching rates (PT per
   session or % of the session value, class rate) live here, moved out of Pro Skill. A new term ends the previous
   one the day before; the same date as the latest corrects it; no backdating; not inside a closed pay period. */

export function PayTermsPanel({ employeeId }: { employeeId: string }) {
  const t = useT();
  const q = usePayTerms(employeeId);
  const [open, setOpen] = useState(false);
  const items = q.data?.items ?? [];

  return (
    <section className="space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="text-sm font-semibold text-ink">{t('hrProfile.pay.title')}</h3>
        {q.data?.canEdit ? (
          <Button size="sm" onClick={() => setOpen(true)}>
            <Plus className="h-4 w-4" aria-hidden />
            {t('hrProfile.pay.add')}
          </Button>
        ) : null}
      </div>
      <QueryState
        isLoading={q.isLoading}
        isError={q.isError}
        error={q.error}
        onRetry={() => void q.refetch()}
        isEmpty={items.length === 0}
        emptyText={t('hrProfile.pay.empty')}
      >
        <Table>
          <thead>
            <tr>
              <Th>{t('hrProfile.pay.col.period')}</Th>
              <Th>{t('hrProfile.pay.col.basis')}</Th>
              <Th align="right">{t('hrProfile.pay.col.amount')}</Th>
              <Th>{t('hrProfile.pay.col.insurance')}</Th>
              <Th>{t('hrProfile.pay.col.teaching')}</Th>
            </tr>
          </thead>
          <tbody>
            {items.map((p) => (
              <tr key={p.id}>
                <Td className="tabular-nums">
                  {fmtDate(p.validFrom)} → {p.validUntil ? fmtDate(p.validUntil) : t('hrProfile.now')}{' '}
                  {p.current ? <Pill tone="ok">{t('hrProfile.pay.current')}</Pill> : null}
                </Td>
                <Td nhan={t('hrProfile.pay.col.basis')}>
                  <div>{t(`hrProfile.pay.basis.${p.payBasis}`)}</div>
                  <div className="text-xs text-muted">
                    {t(`hrProfile.employmentType.${p.employmentType}`)}
                    {p.standardDays ? ` · ${t('hrProfile.pay.standardDaysShort', { n: p.standardDays })}` : ''}
                  </div>
                </Td>
                <Td align="right" nhan={t('hrProfile.pay.col.amount')} className="tabular-nums">
                  {money(p.baseAmount)}
                </Td>
                <Td nhan={t('hrProfile.pay.col.insurance')} className="tabular-nums">
                  {p.insuranceBase !== undefined ? money(p.insuranceBase) : '—'}
                </Td>
                <Td nhan={t('hrProfile.pay.col.teaching')} className="text-xs">
                  <TeachingRates term={p} />
                </Td>
              </tr>
            ))}
          </tbody>
        </Table>
      </QueryState>
      {open ? <PayTermForm employeeId={employeeId} latest={items[0]} onClose={() => setOpen(false)} /> : null}
    </section>
  );
}

function TeachingRates({ term }: { term: PayTerm }) {
  const t = useT();
  const parts: string[] = [];
  if (term.ptRateMode === 'fixed' && term.ptSessionRate !== undefined) {
    parts.push(t('hrProfile.pay.ptFixed', { amount: money(term.ptSessionRate) }));
  }
  if (term.ptRateMode === 'percent' && term.ptSessionPercent !== undefined) {
    parts.push(t('hrProfile.pay.ptPercent', { n: Math.round(term.ptSessionPercent * 1000) / 10 }));
  }
  if (term.classRate !== undefined) parts.push(t('hrProfile.pay.classRate', { amount: money(term.classRate) }));
  return <>{parts.length ? parts.join(' · ') : '—'}</>;
}

function PayTermForm({ employeeId, latest, onClose }: { employeeId: string; latest?: PayTerm; onClose: () => void }) {
  const t = useT();
  const formRef = useRef<HTMLFormElement>(null);
  const m = useAddPayTerm(employeeId);
  const reportError = useBaoLoiGhi();
  const error = m.error instanceof ApiError ? m.error : undefined;
  useEnterChuyenO(formRef);
  useFocusLoiDau(formRef, error);

  const [validFrom, setValidFrom] = useState(toIsoDate(new Date()));
  const [employmentType, setEmploymentType] = useState<EmploymentType>(latest?.employmentType ?? 'official');
  const [payBasis, setPayBasis] = useState<PayBasis>(latest?.payBasis === 'daily' ? 'daily' : 'monthly');
  const [baseAmount, setBaseAmount] = useState<number | null>(latest?.baseAmount ?? null);
  const [insuranceBase, setInsuranceBase] = useState<number | null>(latest?.insuranceBase ?? null);
  const [standardDays, setStandardDays] = useState(latest?.standardDays ? String(latest.standardDays) : '');
  const [ptMode, setPtMode] = useState<PtRateMode | ''>(latest?.ptRateMode ?? '');
  const [ptRate, setPtRate] = useState<number | null>(latest?.ptSessionRate ?? null);
  const [ptPercent, setPtPercent] = useState(
    latest?.ptSessionPercent !== undefined ? String(Math.round(latest.ptSessionPercent * 1000) / 10) : '',
  );
  const [classRate, setClassRate] = useState<number | null>(latest?.classRate ?? null);

  function submit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const percent = ptPercent.trim() === '' ? null : Number(ptPercent.replace(',', '.')) / 100;
    const days = standardDays.trim() === '' ? null : Number(standardDays.replace(',', '.'));
    m.mutate(
      {
        validFrom,
        employmentType,
        payBasis,
        baseAmount,
        insuranceBase,
        standardDays: payBasis === 'monthly' ? days : null,
        ptRateMode: ptMode || null,
        ptSessionRate: ptMode === 'fixed' ? ptRate : null,
        ptSessionPercent: ptMode === 'percent' ? percent : null,
        classRate,
      },
      {
        onSuccess: () => {
          toast.ok(t('hrProfile.saved'));
          onClose();
        },
        onError: reportError,
      },
    );
  }

  return (
    <HopThoai open onOpenChange={(o) => !o && onClose()} title={t('hrProfile.pay.add')} size="lg" focusODau>
      <form id="pay-term-form" ref={formRef} onSubmit={submit} className="space-y-3" noValidate>
        <div className="grid gap-3 sm:grid-cols-2">
          <FormField label={t('hrProfile.validFrom')} htmlFor="pay-from" error={error?.fieldError('validFrom')} required>
            <NgayInput id="pay-from" className="field" value={validFrom} onChange={(e) => setValidFrom(e.target.value)} />
          </FormField>
          <FormField label={t('hrProfile.pay.employmentType')} htmlFor="pay-type" error={error?.fieldError('employmentType')}>
            <select
              id="pay-type"
              className="field"
              value={employmentType}
              onChange={(e) => setEmploymentType(e.target.value as EmploymentType)}
            >
              {EMPLOYMENT_TYPES.map((x) => (
                <option key={x} value={x}>
                  {t(`hrProfile.employmentType.${x}`)}
                </option>
              ))}
            </select>
          </FormField>
          <FormField label={t('hrProfile.pay.col.basis')} error={error?.fieldError('payBasis')} required>
            <NhomChon
              aria-label={t('hrProfile.pay.col.basis')}
              value={payBasis}
              onChange={setPayBasis}
              options={[
                { value: 'monthly', label: t('hrProfile.pay.basis.monthly') },
                { value: 'daily', label: t('hrProfile.pay.basis.daily') },
              ]}
            />
          </FormField>
          <FormField
            label={payBasis === 'monthly' ? t('hrProfile.pay.monthlyAmount') : t('hrProfile.pay.dailyAmount')}
            htmlFor="pay-base"
            error={error?.fieldError('baseAmount')}
            required
          >
            <MoneyInput id="pay-base" value={baseAmount} onValueChange={setBaseAmount} placeholder="0" />
          </FormField>
          <FormField
            label={t('hrProfile.pay.insuranceBase')}
            htmlFor="pay-ins"
            error={error?.fieldError('insuranceBase')}
            hint={t('hrProfile.pay.insuranceHint')}
          >
            <MoneyInput id="pay-ins" value={insuranceBase} onValueChange={setInsuranceBase} placeholder="0" />
          </FormField>
          {payBasis === 'monthly' ? (
            <FormField
              label={t('hrProfile.pay.standardDays')}
              htmlFor="pay-days"
              error={error?.fieldError('standardDays')}
              hint={t('hrProfile.pay.standardDaysHint')}
            >
              <input
                id="pay-days"
                className="field"
                inputMode="decimal"
                value={standardDays}
                onChange={(e) => setStandardDays(e.target.value)}
              />
            </FormField>
          ) : null}
          <FormField label={t('hrProfile.pay.ptMode')} htmlFor="pay-pt-mode" error={error?.fieldError('ptRateMode')}>
            <select id="pay-pt-mode" className="field" value={ptMode} onChange={(e) => setPtMode(e.target.value as PtRateMode | '')}>
              <option value="">{t('hrProfile.none')}</option>
              <option value="fixed">{t('hrProfile.pay.ptModeFixed')}</option>
              <option value="percent">{t('hrProfile.pay.ptModePercent')}</option>
            </select>
          </FormField>
          {ptMode === 'fixed' ? (
            <FormField label={t('hrProfile.pay.ptRate')} htmlFor="pay-pt-rate" error={error?.fieldError('ptSessionRate')} required>
              <MoneyInput id="pay-pt-rate" value={ptRate} onValueChange={setPtRate} placeholder="0" />
            </FormField>
          ) : null}
          {ptMode === 'percent' ? (
            <FormField
              label={t('hrProfile.pay.ptPercentLabel')}
              htmlFor="pay-pt-percent"
              error={error?.fieldError('ptSessionPercent')}
              required
            >
              <input
                id="pay-pt-percent"
                className="field"
                inputMode="decimal"
                value={ptPercent}
                onChange={(e) => setPtPercent(e.target.value)}
              />
            </FormField>
          ) : null}
          <FormField label={t('hrProfile.pay.classRateLabel')} htmlFor="pay-class" error={error?.fieldError('classRate')}>
            <MoneyInput id="pay-class" value={classRate} onValueChange={setClassRate} placeholder="0" />
          </FormField>
        </div>
        <p className="text-xs text-muted">{t('hrProfile.pay.rules')}</p>
        <div className="flex justify-end gap-2 pt-2">
          <Button variant="ghost" onClick={onClose}>
            {t('action.huy')}
          </Button>
          <Button type="submit" form="pay-term-form" disabled={m.isPending || baseAmount === null}>
            {m.isPending ? t('state.dangLuu') : t('action.luu')}
          </Button>
        </div>
      </form>
    </HopThoai>
  );
}
