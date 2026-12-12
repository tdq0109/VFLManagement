'use client';

import { useId, useRef, useState } from 'react';
import { X } from 'lucide-react';
import { Button, FormField, HopThoai, MoneyInput, NhomChon, toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { useEnterChuyenO } from '@/lib/hooks/useEnterChuyenO';
import { useFocusLoiDau } from '@/lib/hooks/useFocusLoiDau';
import { useSetActivationThreshold } from '../hooks/useSanPhamMutations';
import type { ActivationMode, ActivationThresholdResult } from '../types';

/* S-15: bulk activation threshold. Shown at the bottom of the product list once at least one product is
   ticked: choose a minimum amount (giá sàn) or a percentage and apply it to every ticked product. The backend
   skips products that cannot take it (fees, trial tickets, amount above the price) and says why; that list
   stays under the bar until closed. Selection is cleared after a successful run. */

interface Props {
  ids: readonly string[];
  onClearSelection: () => void;
}

export function ActivationThresholdBar({ ids, onClearSelection }: Props) {
  const t = useT();
  const [open, setOpen] = useState(false);
  const [skipped, setSkipped] = useState<ActivationThresholdResult['skipped']>([]);

  return (
    <>
      {skipped.length ? (
        <div role="status" className="rounded-card border border-warn/30 bg-pill-warn-bg px-3 py-2 text-sm text-pill-warn-fg">
          <div className="flex items-start justify-between gap-2">
            <p className="font-semibold">{t('sanPham.nguong.boQua', { so: skipped.length })}</p>
            <Button
              variant="ghost"
              size="icon"
              className="border-0 bg-transparent text-pill-warn-fg hover:bg-surface/60"
              aria-label={t('action.dong')}
              onClick={() => setSkipped([])}
            >
              <X className="h-4 w-4" aria-hidden />
            </Button>
          </div>
          <ul className="mt-1 space-y-0.5 text-xs">
            {skipped.map((s) => (
              <li key={s.productId}>
                <span className="font-semibold">{s.name ?? s.productId}</span> — {s.reason}
              </li>
            ))}
          </ul>
        </div>
      ) : null}

      {ids.length ? (
        <div
          role="toolbar"
          aria-label={t('sanPham.nguong.thaoTac')}
          className="sticky bottom-3 z-20 flex flex-wrap items-center gap-2 rounded-card border border-brand/30 bg-surface px-3 py-2 text-sm shadow-menu"
        >
          <span className="font-semibold tabular-nums text-brand-ink">{t('sanPham.nguong.daChon', { so: ids.length })}</span>
          <Button size="sm" onClick={() => setOpen(true)}>
            {t('sanPham.nguong.dat')}
          </Button>
          <Button size="sm" variant="ghost" onClick={onClearSelection}>
            {t('sanPham.nguong.boChon')}
          </Button>
        </div>
      ) : null}

      {open ? (
        <ThresholdDialog
          ids={ids}
          onClose={() => setOpen(false)}
          onDone={(result) => {
            setSkipped(result.skipped);
            setOpen(false);
            onClearSelection();
          }}
        />
      ) : null}
    </>
  );
}

function ThresholdDialog({
  ids,
  onClose,
  onDone,
}: {
  ids: readonly string[];
  onClose: () => void;
  onDone: (result: ActivationThresholdResult) => void;
}) {
  const t = useT();
  const uid = useId();
  const formId = `${uid}-form`;
  const formRef = useRef<HTMLFormElement>(null);
  const m = useSetActivationThreshold();
  const [mode, setMode] = useState<ActivationMode>('amount');
  const [amount, setAmount] = useState<number | null>(null);
  const [percent, setPercent] = useState<string>('');
  const loi = m.error instanceof ApiError ? m.error : undefined;
  useEnterChuyenO(formRef, true);
  useFocusLoiDau(formRef, m.error);

  const filled = mode === 'amount' ? amount !== null : percent !== '';

  function submit(e: React.FormEvent) {
    e.preventDefault();
    if (m.isPending || !filled) return;
    m.mutate(
      {
        productIds: [...ids],
        mode,
        amount: mode === 'amount' ? (amount ?? undefined) : undefined,
        percent: mode === 'percent' ? Number(percent) : undefined,
      },
      {
        onSuccess: (result) => {
          toast.ok(t('sanPham.nguong.daDat', { so: result.updated }));
          onDone(result);
        },
      },
    );
  }

  return (
    <HopThoai
      open
      onOpenChange={(o) => {
        if (!o) onClose();
      }}
      title={t('sanPham.nguong.dat')}
      description={t('sanPham.nguong.moTaHop', { so: ids.length })}
      chuaLuu={filled && !m.isPending}
      focusODau
    >
      <form id={formId} ref={formRef} onSubmit={submit} className="space-y-3">
        <FormField label={t('sanPham.thuToiThieu')} error={loi?.fieldError('mode')}>
          <NhomChon
            aria-label={t('sanPham.thuToiThieu')}
            value={mode}
            onChange={setMode}
            options={[
              { value: 'amount', label: t('sanPham.nguong.soTien') },
              { value: 'percent', label: t('sanPham.nguong.phanTram') },
            ]}
          />
        </FormField>
        {mode === 'amount' ? (
          <FormField
            label={t('sanPham.nguong.nhanSoTien')}
            htmlFor={`${uid}-amount`}
            required
            error={loi?.fieldError('amount')}
            hint={t('sanPham.nguong.goiYSoTien')}
          >
            <MoneyInput id={`${uid}-amount`} value={amount} onValueChange={setAmount} />
          </FormField>
        ) : (
          <FormField
            label={t('sanPham.nguong.nhanPhanTram')}
            htmlFor={`${uid}-percent`}
            required
            error={loi?.fieldError('percent')}
            hint={t('sanPham.thuToiThieuGoiY')}
          >
            <input
              id={`${uid}-percent`}
              type="number"
              min={0}
              max={100}
              className="field"
              value={percent}
              onChange={(e) => setPercent(e.target.value)}
            />
          </FormField>
        )}
        {loi?.fieldError('productIds') ? <p className="text-xs text-bad">{loi.fieldError('productIds')}</p> : null}
        <p className="text-xs text-muted">{t('sanPham.nguong.luuY')}</p>
        <div className="flex justify-end gap-2 pt-1">
          <Button variant="ghost" onClick={onClose} disabled={m.isPending}>
            {t('action.huy')}
          </Button>
          <Button type="submit" form={formId} disabled={m.isPending || !filled}>
            {t('sanPham.nguong.apDung', { so: ids.length })}
          </Button>
        </div>
      </form>
    </HopThoai>
  );
}
