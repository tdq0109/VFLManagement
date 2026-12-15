'use client';

import { useRef, useState } from 'react';
import { Button, ChonMot, FormField, HopThoai, NgayInput, NhomChon, VungNhap } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useEnterChuyenO } from '@/lib/hooks/useEnterChuyenO';
import type { PreviewRow, ProductOption, RowAction } from './types';

/* The package change of one row (fee CN / NC / BL, UPGRADE contract, contract marked BẢO LƯU): which package,
   and the recipient / new package / freeze dates. Nothing chosen = the suggestion; "money only" = record the
   row's money, no change. A BẢO LƯU contract freezes the package it creates, so only the dates are asked. */
export function PackageChangeDialog({
  row,
  action,
  products,
  onSave,
  onClose,
}: {
  row: PreviewRow;
  action?: RowAction;
  products: ProductOption[];
  onSave: (a: RowAction) => void;
  onClose: () => void;
}) {
  const t = useT();
  const sug = row.suggestion ?? {};
  const [skip, setSkip] = useState(action?.skip === true);
  const [a, setA] = useState<RowAction>({
    membershipId: action?.membershipId ?? sug.membershipId ?? '',
    recipientName: action?.recipientName ?? '',
    recipientPhone: action?.recipientPhone ?? '',
    targetVersionId: action?.targetVersionId ?? '',
    validUntil: action?.validUntil ?? sug.validUntil ?? '',
    freezeFrom: action?.freezeFrom ?? sug.freezeFrom ?? '',
    freezeTo: action?.freezeTo ?? sug.freezeTo ?? '',
  });
  const upgradeFee = row.change === 'upgrade' && row.kind === 'fee';
  const newPackage = row.change === 'freeze' && row.kind !== 'fee';
  const goi = (row.packages ?? []).map((p) => ({
    giaTri: p.id,
    nhan: `${p.membershipNo} · ${p.productName}`,
    phu: `${t(`contractImport.packageStatus.${p.status}`)}${p.validUntil ? ` · ${t('contractImport.until')} ${p.validUntil}` : ''}${p.contractNo ? ` · ${p.contractNo}` : ''}`,
  }));
  const goiMoi = products.map((p) => ({ giaTri: p.versionId, nhan: `${p.code} · ${p.name}` }));
  const set = (patch: Partial<RowAction>) => setA((cur) => ({ ...cur, ...patch }));
  const formRef = useRef<HTMLFormElement>(null);
  useEnterChuyenO(formRef);

  return (
    <HopThoai
      open
      onOpenChange={(m) => (!m ? onClose() : undefined)}
      title={t(`contractImport.change.${row.change}`)}
      size="md"
      focusODau
    >
      <VungNhap>
        <form
          ref={formRef}
          className="space-y-4"
          onSubmit={(e) => {
            e.preventDefault();
            onSave(skip ? { skip: true } : clean(a));
            onClose();
          }}
        >
          <p className="text-sm text-muted">
            {t('contractImport.change.row', { row: row.rowNo, name: row.customer?.name ?? '—' })}
          </p>
          <NhomChon
            aria-label={t('contractImport.change.mode')}
            value={skip ? 'skip' : 'apply'}
            onChange={(v) => setSkip(v === 'skip')}
            options={[
              { value: 'apply', label: t('contractImport.change.apply') },
              { value: 'skip', label: newPackage ? t('contractImport.change.noFreeze') : t('contractImport.change.skip') },
            ]}
          />
          {skip ? null : (
            <>
              {newPackage ? (
                <p className="text-sm text-muted">{t('contractImport.change.freezeNewHint')}</p>
              ) : (
                <FormField label={t(`contractImport.change.package.${row.change}`)} htmlFor={`goi-${row.rowNo}`} required>
                  <ChonMot
                    id={`goi-${row.rowNo}`}
                    muc={goi}
                    giaTri={a.membershipId ?? ''}
                    onChange={(v) => set({ membershipId: v ?? '' })}
                    placeholder={t('contractImport.change.pickPackage')}
                  />
                </FormField>
              )}
              {row.change === 'transfer' ? (
                <div className="grid gap-3 sm:grid-cols-2">
                  <FormField label={t('contractImport.change.recipientName')} htmlFor={`nn-${row.rowNo}`} required>
                    <input
                      id={`nn-${row.rowNo}`}
                      className="field"
                      value={a.recipientName ?? ''}
                      onChange={(e) => set({ recipientName: e.target.value })}
                    />
                  </FormField>
                  <FormField label={t('contractImport.change.recipientPhone')} htmlFor={`sdt-${row.rowNo}`}>
                    <input
                      id={`sdt-${row.rowNo}`}
                      className="field"
                      inputMode="tel"
                      value={a.recipientPhone ?? ''}
                      onChange={(e) => set({ recipientPhone: e.target.value })}
                    />
                  </FormField>
                  <p className="text-xs text-muted sm:col-span-2">{t('contractImport.change.recipientHint')}</p>
                </div>
              ) : null}
              {upgradeFee ? (
                <div className="grid gap-3 sm:grid-cols-2">
                  <FormField label={t('contractImport.change.target')} htmlFor={`moi-${row.rowNo}`} required>
                    <ChonMot
                      id={`moi-${row.rowNo}`}
                      muc={goiMoi}
                      giaTri={a.targetVersionId ?? ''}
                      onChange={(v) => set({ targetVersionId: v ?? '' })}
                      placeholder={t('contractImport.change.pickTarget')}
                    />
                  </FormField>
                  <FormField label={t('contractImport.change.validUntil')} htmlFor={`den-${row.rowNo}`}
                    hint={t('contractImport.change.validUntilHint')}>
                    <NgayInput
                      id={`den-${row.rowNo}`}
                      value={a.validUntil ?? ''}
                      onChange={(e) => set({ validUntil: e.target.value })}
                    />
                  </FormField>
                </div>
              ) : null}
              {row.change === 'freeze' ? (
                <div className="grid gap-3 sm:grid-cols-2">
                  <FormField label={t('contractImport.change.freezeFrom')} htmlFor={`bl-tu-${row.rowNo}`} required>
                    <NgayInput
                      id={`bl-tu-${row.rowNo}`}
                      value={a.freezeFrom ?? ''}
                      onChange={(e) => set({ freezeFrom: e.target.value })}
                    />
                  </FormField>
                  <FormField label={t('contractImport.change.freezeTo')} htmlFor={`bl-den-${row.rowNo}`} required>
                    <NgayInput
                      id={`bl-den-${row.rowNo}`}
                      value={a.freezeTo ?? ''}
                      onChange={(e) => set({ freezeTo: e.target.value })}
                    />
                  </FormField>
                </div>
              ) : null}
            </>
          )}
          <div className="flex justify-end gap-2">
            <Button type="button" variant="ghost" onClick={onClose}>
              {t('action.huy')}
            </Button>
            <Button type="submit" data-nut-luu>
              {t('action.luu')}
            </Button>
          </div>
        </form>
      </VungNhap>
    </HopThoai>
  );
}

/* Only what was filled; the server takes the suggestion for the rest. */
function clean(a: RowAction): RowAction {
  const out: RowAction = {};
  (Object.keys(a) as (keyof RowAction)[]).forEach((k) => {
    const v = a[k];
    if (typeof v === 'string' && v.trim() !== '') (out as Record<string, unknown>)[k] = v.trim();
  });
  return out;
}

/* One line on the table: what the import will do with the row's package. */
export function changeSummary(
  t: ReturnType<typeof useT>,
  row: PreviewRow,
  action: RowAction | undefined,
): string {
  if (row.change === 'freeze' && row.kind !== 'fee') {
    if (action?.skip) return t('contractImport.change.noFreeze');
    return t('contractImport.change.will.freezeNew', {
      from: action?.freezeFrom ?? row.suggestion?.freezeFrom ?? '—',
      to: action?.freezeTo ?? row.suggestion?.freezeTo ?? '—',
    });
  }
  if (action?.skip) return t('contractImport.change.moneyOnly');
  const id = action?.membershipId ?? row.suggestion?.membershipId;
  const p = (row.packages ?? []).find((x) => x.id === id);
  if (!p) return row.change === 'upgrade' && row.kind !== 'fee'
    ? t('contractImport.change.keepOld')
    : t('contractImport.change.notChosen');
  if (row.change === 'transfer' && !action?.recipientName) return t('contractImport.change.noRecipient', { goi: p.membershipNo });
  if (row.change === 'upgrade' && row.kind === 'fee' && !action?.targetVersionId) {
    return t('contractImport.change.noTarget', { goi: p.membershipNo });
  }
  return t(`contractImport.change.will.${row.change}`, { goi: p.membershipNo });
}
