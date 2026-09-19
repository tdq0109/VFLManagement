'use client';

import { useState } from 'react';
import { Play } from 'lucide-react';
import { Button, ConfirmDialog, QueryState } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDateTime } from '@/lib/format';
import { useActivateMembership, newMembershipCommandKey } from '../hooks/useMembershipMutations';
import type { MembershipEligibility, MembershipPackage } from '../types';
import { MembershipStatusPill } from './MembershipStatusPill';

function Row({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div className="grid grid-cols-[7rem_1fr] gap-2 py-1.5 text-sm">
      <span className="text-muted">{label}</span>
      <span className="min-w-0 text-ink">{children}</span>
    </div>
  );
}

interface Props {
  membership: MembershipPackage;
  eligibility?: MembershipEligibility;
  eligibilityLoading: boolean;
  eligibilityError?: unknown;
  onRetryEligibility: () => void;
}

export function MembershipOverview({
  membership,
  eligibility,
  eligibilityLoading,
  eligibilityError,
  onRetryEligibility,
}: Props) {
  const t = useT();
  const activate = useActivateMembership();
  const [confirming, setConfirming] = useState(false);
  const [commandKey, setCommandKey] = useState(() => newMembershipCommandKey('activate'));
  const activation = eligibility?.allowedActions.activate;

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-2">
          <MembershipStatusPill status={membership.status} />
          <span className="text-sm text-muted">{membership.membershipNo}</span>
        </div>
        {activation ? (
          <Button
            size="sm"
            variant="ghost"
            disabled={!activation.allowed || activate.isPending}
            title={!activation.allowed ? t(`membership.reason.${activation.reason ?? 'NOT_ELIGIBLE'}`) : undefined}
            onClick={() => setConfirming(true)}
          >
            <Play className="h-4 w-4" />
            {t('membership.action.activate')}
          </Button>
        ) : null}
      </div>

      <div className="divide-y divide-line">
        <Row label={t('membership.field.product')}>{membership.productName}</Row>
        <Row label={t('membership.field.validFrom')}>{fmtDateTime(membership.validFrom)}</Row>
        <Row label={t('membership.field.validUntil')}>{fmtDateTime(membership.validUntil)}</Row>
        <Row label={t('membership.field.activatedAt')}>{fmtDateTime(membership.activatedAt)}</Row>
        <Row label={t('membership.field.maxParticipants')}>{membership.maxParticipants ?? '—'}</Row>
        <Row label={t('chung.ghiChu')}>{membership.notes ?? '—'}</Row>
      </div>

      <div className="space-y-2 border-t border-line pt-4">
        <p className="text-sm font-semibold text-ink">{t('membership.eligibility.title')}</p>
        <QueryState
          isLoading={eligibilityLoading}
          isError={eligibilityError != null}
          error={eligibilityError}
          onRetry={onRetryEligibility}
        >
          <div className="space-y-2">
            {(eligibility?.conditions ?? []).map((condition) => (
              <div key={condition.code} className="flex items-start justify-between gap-3 text-sm">
                <div className="min-w-0">
                  <p className="font-medium text-ink">{t(`membership.condition.${condition.code}`)}</p>
                  {condition.detail ? <p className="text-xs text-muted">{condition.detail}</p> : null}
                </div>
                <span className={condition.met ? 'text-ok' : condition.policyBlocked ? 'text-warn' : 'text-bad'}>
                  {condition.met
                    ? t('membership.eligibility.met')
                    : condition.policyBlocked
                      ? t('membership.eligibility.policyBlocked')
                      : t('membership.eligibility.notMet')}
                </span>
              </div>
            ))}
          </div>
        </QueryState>
      </div>

      <ConfirmDialog
        open={confirming}
        onOpenChange={(open) => {
          if (!activate.isPending) setConfirming(open);
        }}
        title={t('membership.activateConfirm.title')}
        description={t('membership.activateConfirm.description')}
        confirmLabel={t('membership.action.activate')}
        pending={activate.isPending}
        onConfirm={() => {
          activate.mutate(
            { id: membership.id, expectedVersion: membership.updatedAt, idempotencyKey: commandKey },
            {
              onSuccess: () => {
                setConfirming(false);
                setCommandKey(newMembershipCommandKey('activate'));
              },
            },
          );
        }}
      />
    </div>
  );
}
