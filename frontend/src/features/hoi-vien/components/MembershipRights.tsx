'use client';

import { QueryState, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDateTime } from '@/lib/format';
import type { MembershipEntitlement, MembershipParticipant } from '../types';

export function MembershipParticipants({
  data,
  isLoading,
  error,
  onRetry,
}: {
  data?: MembershipParticipant[];
  isLoading: boolean;
  error?: unknown;
  onRetry: () => void;
}) {
  const t = useT();
  return (
    <QueryState
      isLoading={isLoading}
      isError={error != null}
      error={error}
      isEmpty={data?.length === 0}
      emptyText={t('membership.participants.empty')}
      onRetry={onRetry}
    >
      <div className="divide-y divide-line">
        {(data ?? []).map((participant) => (
          <div key={participant.id} className="space-y-1 py-3 text-sm">
            <div className="flex items-center justify-between gap-2">
              <span className="font-semibold text-ink">{participant.customerName}</span>
              <span className="text-xs text-muted">{participant.relationshipLabel ?? t('membership.participants.user')}</span>
            </div>
            <p className="text-xs text-muted">
              {t('membership.participants.validity', {
                from: fmtDateTime(participant.validFrom),
                to: fmtDateTime(participant.validUntil),
              })}
            </p>
            {participant.contactMasked ? <p className="text-xs text-warn">{t('membership.participants.masked')}</p> : null}
          </div>
        ))}
      </div>
    </QueryState>
  );
}

function units(value: number | undefined, unlimited: boolean, t: (key: string) => string): string {
  if (unlimited) return t('membership.entitlements.unlimited');
  return value == null ? t('membership.entitlements.hidden') : String(value);
}

export function MembershipEntitlements({
  data,
  branches,
  isLoading,
  error,
  onRetry,
}: {
  data?: MembershipEntitlement[];
  branches?: string[];
  isLoading: boolean;
  error?: unknown;
  onRetry: () => void;
}) {
  const t = useT();
  return (
    <div className="space-y-4">
      <QueryState
        isLoading={isLoading}
        isError={error != null}
        error={error}
        isEmpty={data?.length === 0}
        emptyText={t('membership.entitlements.empty')}
        onRetry={onRetry}
      >
        <Table>
          <thead>
            <tr>
              <Th>{t('membership.entitlements.benefit')}</Th>
              <Th align="right">{t('membership.entitlements.balance')}</Th>
              <Th align="right">{t('membership.entitlements.reserved')}</Th>
              <Th align="right">{t('membership.entitlements.available')}</Th>
            </tr>
          </thead>
          <tbody>
            {(data ?? []).map((entitlement) => (
              <tr key={entitlement.id}>
                <Td>
                  <p className="font-medium">{entitlement.serviceTypeName}</p>
                  <p className="text-xs text-muted">{entitlement.usageKind}</p>
                </Td>
                <Td align="right">{units(entitlement.balanceUnits, entitlement.isUnlimited, t)}</Td>
                <Td align="right">{units(entitlement.reservedUnits, entitlement.isUnlimited, t)}</Td>
                <Td align="right">{units(entitlement.availableUnits, entitlement.isUnlimited, t)}</Td>
              </tr>
            ))}
          </tbody>
        </Table>
      </QueryState>

      <div className="border-t border-line pt-3">
        <p className="text-sm font-semibold text-ink">{t('membership.branches.title')}</p>
        <p className="mt-1 text-sm text-muted">
          {branches && branches.length > 0 ? branches.join(', ') : t('membership.branches.empty')}
        </p>
      </div>
    </div>
  );
}
