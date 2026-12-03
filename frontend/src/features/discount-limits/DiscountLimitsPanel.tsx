'use client';

import { useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Button, Card, FormField, HopThoai, QueryState, toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { keys } from '@/lib/query/keys';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { useEnterChuyenO } from '@/lib/hooks/useEnterChuyenO';
import { useFocusLoiDau } from '@/lib/hooks/useFocusLoiDau';
import { discountLimitsApi, type DiscountLimits } from './api';

/* Company discount limits: up to `selfApplyRate` of the list price (promotions + voucher + manual
   discount together) anyone applies at once; above it, up to `ceilingRate`, the quote waits for a
   club manager or the executive board. Only ADMIN / DIRECTOR edit (backend checks again). */

const percent = (r: number) => `${Math.round(r * 1000) / 10}%`;

export function DiscountLimitsPanel() {
  const t = useT();
  const q = useQuery({ queryKey: keys.discountLimits, queryFn: discountLimitsApi.get });
  const [editing, setEditing] = useState(false);

  return (
    <Card className="space-y-2">
      <div className="flex flex-wrap items-start justify-between gap-2">
        <div>
          <h2 className="text-sm font-bold text-ink">{t('discountLimits.title')}</h2>
          <p className="text-xs text-muted">{t('discountLimits.hint')}</p>
        </div>
        {q.data?.canEdit ? (
          <Button variant="ghost" size="sm" onClick={() => setEditing(true)}>
            {t('action.sua')}
          </Button>
        ) : null}
      </div>
      <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
        {q.data ? (
          <dl className="grid grid-cols-2 gap-3 text-sm max-md:grid-cols-1">
            <div>
              <dt className="text-xs text-muted">{t('discountLimits.selfApply')}</dt>
              <dd className="font-medium tabular-nums text-ink">{percent(q.data.selfApplyRate)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted">{t('discountLimits.ceiling')}</dt>
              <dd className="font-medium tabular-nums text-ink">{percent(q.data.ceilingRate)}</dd>
            </div>
          </dl>
        ) : null}
      </QueryState>
      {editing && q.data ? <EditLimits current={q.data} onClose={() => setEditing(false)} /> : null}
    </Card>
  );
}

function EditLimits({ current, onClose }: { current: DiscountLimits; onClose: () => void }) {
  const t = useT();
  const qc = useQueryClient();
  const reportError = useBaoLoiGhi();
  const formRef = useRef<HTMLFormElement>(null);
  const [selfApply, setSelfApply] = useState(String(Math.round(current.selfApplyRate * 1000) / 10));
  const [ceiling, setCeiling] = useState(String(Math.round(current.ceilingRate * 1000) / 10));
  const m = useMutation({
    mutationFn: () =>
      discountLimitsApi.save({
        selfApplyRate: Number(selfApply.replace(',', '.')) / 100,
        ceilingRate: Number(ceiling.replace(',', '.')) / 100,
      }),
    onSuccess: async () => {
      await qc.invalidateQueries({ queryKey: keys.discountLimits });
      toast.ok(t('discountLimits.saved'));
      onClose();
    },
    onError: reportError,
  });
  const error = m.error instanceof ApiError ? m.error : undefined;
  useEnterChuyenO(formRef);
  useFocusLoiDau(formRef, error);

  return (
    <HopThoai open onOpenChange={(o) => !o && onClose()} title={t('discountLimits.title')} focusODau>
      <form
        ref={formRef}
        className="space-y-3"
        noValidate
        onSubmit={(e) => {
          e.preventDefault();
          m.mutate();
        }}
      >
        <FormField
          label={t('discountLimits.selfApply')}
          htmlFor="dl-self"
          hint={t('discountLimits.selfApplyHint')}
          error={error?.fieldError('selfApplyRate')}
          required
        >
          <div className="flex items-center gap-2">
            <input id="dl-self" className="field w-28 text-right tabular-nums" inputMode="decimal" value={selfApply}
              onChange={(e) => setSelfApply(e.target.value.replace(/[^0-9.,]/g, ''))} />
            <span className="text-sm text-muted">%</span>
          </div>
        </FormField>
        <FormField
          label={t('discountLimits.ceiling')}
          htmlFor="dl-ceiling"
          hint={t('discountLimits.ceilingHint')}
          error={error?.fieldError('ceilingRate')}
          required
        >
          <div className="flex items-center gap-2">
            <input id="dl-ceiling" className="field w-28 text-right tabular-nums" inputMode="decimal" value={ceiling}
              onChange={(e) => setCeiling(e.target.value.replace(/[^0-9.,]/g, ''))} />
            <span className="text-sm text-muted">%</span>
          </div>
        </FormField>
        <div className="flex justify-end gap-2 pt-2">
          <Button variant="ghost" onClick={onClose}>
            {t('action.huy')}
          </Button>
          <Button type="submit" disabled={m.isPending || selfApply.trim() === '' || ceiling.trim() === ''}>
            {m.isPending ? t('state.dangLuu') : t('action.luu')}
          </Button>
        </div>
      </form>
    </HopThoai>
  );
}
