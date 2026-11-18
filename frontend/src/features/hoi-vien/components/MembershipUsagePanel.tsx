'use client';

import { useState } from 'react';
import { ListPlus } from 'lucide-react';
import { Button, ConfirmDialog, FormField, Pagination, QueryState, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { fmtDateTime } from '@/lib/format';
import { useAdjustMembershipUsage, newMembershipCommandKey } from '../hooks/useMembershipMutations';
import type { MembershipEntitlement, UsageLedgerEntry } from '../types';
import type { Paged } from '@/lib/api/types';

interface Props {
  membershipId: string;
  entitlements: MembershipEntitlement[];
  data?: Paged<UsageLedgerEntry>;
  page: number;
  onPageChange: (page: number) => void;
  isLoading: boolean;
  error?: unknown;
  onRetry: () => void;
  canAdjust: boolean;
}

export function MembershipUsagePanel({
  membershipId,
  entitlements,
  data,
  page,
  onPageChange,
  isLoading,
  error,
  onRetry,
  canAdjust,
}: Props) {
  const t = useT();
  const adjust = useAdjustMembershipUsage();
  const [editing, setEditing] = useState(false);
  const [reviewing, setReviewing] = useState(false);
  const [entitlementId, setEntitlementId] = useState('');
  const [delta, setDelta] = useState('');
  const [reason, setReason] = useState('');
  const [source, setSource] = useState('');
  const [commandKey, setCommandKey] = useState(() => newMembershipCommandKey('usage-adjustment'));
  const fieldErrors = adjust.error instanceof ApiError ? adjust.error.fieldErrors : {};
  const deltaNumber = Number(delta);
  const ready = entitlementId !== '' && Number.isInteger(deltaNumber) && deltaNumber !== 0 && reason.trim() !== '';

  function payloadChanged() {
    setCommandKey(newMembershipCommandKey('usage-adjustment'));
  }

  function resetForm() {
    setEditing(false);
    setReviewing(false);
    setEntitlementId('');
    setDelta('');
    setReason('');
    setSource('');
    setCommandKey(newMembershipCommandKey('usage-adjustment'));
    adjust.reset();
  }

  return (
    <div className="space-y-4">
      {canAdjust ? (
        <div className="flex justify-end">
          <Button size="sm" variant="ghost" onClick={() => setEditing((value) => !value)}>
            <ListPlus className="h-4 w-4" />
            {t('membership.usage.adjust')}
          </Button>
        </div>
      ) : null}

      {editing ? (
        <div className="space-y-3 border-b border-line pb-4">
          <FormField label={t('membership.usage.entitlement')} htmlFor="usage-entitlement" error={fieldErrors.entitlementId} required>
            <select
              id="usage-entitlement"
              className="field"
              value={entitlementId}
              onChange={(event) => {
                setEntitlementId(event.target.value);
                payloadChanged();
              }}
            >
              <option value="">{t('membership.usage.chooseEntitlement')}</option>
              {entitlements.filter((item) => !item.isUnlimited).map((item) => (
                <option key={item.id} value={item.id}>{item.serviceTypeName} · {item.usageKind}</option>
              ))}
            </select>
          </FormField>
          <FormField label={t('membership.usage.delta')} htmlFor="usage-delta" error={fieldErrors.deltaUnits} required>
            <input
              id="usage-delta"
              type="number"
              step="1"
              className="field"
              value={delta}
              onChange={(event) => {
                setDelta(event.target.value);
                payloadChanged();
              }}
            />
          </FormField>
          <FormField label={t('membership.usage.reason')} htmlFor="usage-reason" error={fieldErrors.reason} required>
            <textarea
              id="usage-reason"
              className="field min-h-20"
              value={reason}
              onChange={(event) => {
                setReason(event.target.value);
                payloadChanged();
              }}
            />
          </FormField>
          <FormField label={t('membership.usage.source')} htmlFor="usage-source" error={fieldErrors.source}>
            <input
              id="usage-source"
              className="field"
              value={source}
              onChange={(event) => {
                setSource(event.target.value);
                payloadChanged();
              }}
            />
          </FormField>
          <div className="flex justify-end gap-2">
            <Button size="sm" variant="ghost" onClick={resetForm}>{t('action.huy')}</Button>
            <Button size="sm" disabled={!ready} onClick={() => setReviewing(true)}>{t('membership.usage.review')}</Button>
          </div>
        </div>
      ) : null}

      <QueryState
        isLoading={isLoading}
        isError={error != null}
        error={error}
        isEmpty={data?.items.length === 0}
        emptyText={t('membership.usage.empty')}
        onRetry={onRetry}
      >
        <div className="space-y-3">
          <Table>
            <thead><tr><Th>{t('membership.usage.time')}</Th><Th>{t('membership.usage.type')}</Th><Th align="right">{t('membership.usage.delta')}</Th></tr></thead>
            <tbody>
              {(data?.items ?? []).map((entry) => (
                <tr key={entry.id}>
                  <Td><p>{fmtDateTime(entry.occurredAt)}</p><p className="text-xs text-muted">{entry.reason ?? '—'}</p></Td>
                  <Td>{entry.entryType}</Td>
                  <Td align="right" className={entry.deltaUnits < 0 ? 'text-bad' : 'text-ok'}>{entry.deltaUnits > 0 ? '+' : ''}{entry.deltaUnits}</Td>
                </tr>
              ))}
            </tbody>
          </Table>
          <Pagination page={page} pageCount={data?.totalPages ?? 0} onPageChange={onPageChange} tongSo={data?.total} kichThuoc={data?.pageSize} />
        </div>
      </QueryState>

      <ConfirmDialog
        open={reviewing}
        onOpenChange={(open) => {
          if (!adjust.isPending) setReviewing(open);
        }}
        title={t('membership.usage.confirmTitle')}
        description={t('membership.usage.confirmDescription', { delta: deltaNumber })}
        confirmLabel={t('chung.xacNhan')}
        pending={adjust.isPending}
        onConfirm={() => {
          if (!ready) return;
          adjust.mutate(
            {
              id: membershipId,
              command: {
                entitlementId,
                deltaUnits: deltaNumber,
                reason: reason.trim(),
                source: source.trim() || undefined,
                idempotencyKey: commandKey,
              },
            },
            { onSuccess: resetForm },
          );
        }}
      />
    </div>
  );
}
