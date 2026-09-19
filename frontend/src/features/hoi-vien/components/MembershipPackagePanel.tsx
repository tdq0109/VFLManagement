'use client';

import { useState } from 'react';
import { QueryState, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDate } from '@/lib/format';
import { cn } from '@/lib/utils';
import {
  useMemberPackages,
  useMembershipAssignments,
  useMembershipBranchAccess,
  useMembershipChanges,
  useMembershipEligibility,
  useMembershipEmployees,
  useMembershipEntitlements,
  useMembershipFreezes,
  useMembershipPackage,
  useMembershipParticipants,
  useMembershipUsage,
} from '../hooks/useMembershipQueries';
import type { HoiVienPermissionState } from '../types';
import { MembershipAssignmentsPanel } from './MembershipAssignmentsPanel';
import { MembershipOverview } from './MembershipOverview';
import { MembershipParticipants, MembershipEntitlements } from './MembershipRights';
import { MembershipRequestsPanel } from './MembershipRequestsPanel';
import { MembershipStatusPill } from './MembershipStatusPill';
import { MembershipUsagePanel } from './MembershipUsagePanel';

type Tab = 'overview' | 'participants' | 'entitlements' | 'usage' | 'requests' | 'assignments';

export function MembershipPackagePanel({
  memberId,
  memberLocationId,
  queryScope,
  permissions,
}: {
  memberId: string;
  memberLocationId: string;
  queryScope: object;
  permissions: HoiVienPermissionState;
}) {
  const t = useT();
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [tab, setTab] = useState<Tab>('overview');
  const [usagePage, setUsagePage] = useState(1);
  const packages = useMemberPackages(memberId, queryScope);
  const effectiveSelectedId =
    selectedId && packages.data?.items.some((item) => item.id === selectedId)
      ? selectedId
      : (packages.data?.items[0]?.id ?? null);
  const selected = useMembershipPackage(effectiveSelectedId, queryScope);
  const canManage = permissions.canManagePackage(memberLocationId);
  const canReadUsage = permissions.canReadUsage(memberLocationId);
  const canAdjustUsage = permissions.canAdjustUsage(memberLocationId);
  const eligibilityNeeded = tab === 'overview' || (tab === 'requests' && canManage);
  const eligibility = useMembershipEligibility(effectiveSelectedId, queryScope, eligibilityNeeded);
  const participantsNeeded = tab === 'participants' || (tab === 'requests' && canManage);
  const participants = useMembershipParticipants(effectiveSelectedId, queryScope, participantsNeeded);
  const entitlementsNeeded = tab === 'entitlements' || (tab === 'usage' && canReadUsage);
  const entitlements = useMembershipEntitlements(effectiveSelectedId, queryScope, entitlementsNeeded);
  const branches = useMembershipBranchAccess(effectiveSelectedId, queryScope, tab === 'entitlements');
  const usage = useMembershipUsage(effectiveSelectedId, queryScope, usagePage, tab === 'usage' && canReadUsage);
  const freezes = useMembershipFreezes(effectiveSelectedId, queryScope, tab === 'requests' && canManage);
  const changes = useMembershipChanges(effectiveSelectedId, queryScope, 1, tab === 'requests' && canManage);
  const assignments = useMembershipAssignments(effectiveSelectedId, queryScope, tab === 'assignments' && canManage);
  const employees = useMembershipEmployees(queryScope, tab === 'assignments' && canManage);

  const tabs: Array<{ id: Tab; label: string; visible: boolean }> = [
    { id: 'overview', label: t('membership.tab.overview'), visible: true },
    { id: 'participants', label: t('membership.tab.participants'), visible: true },
    { id: 'entitlements', label: t('membership.tab.entitlements'), visible: true },
    { id: 'usage', label: t('membership.tab.usage'), visible: canReadUsage },
    { id: 'requests', label: t('membership.tab.requests'), visible: canManage },
    { id: 'assignments', label: t('membership.tab.assignments'), visible: canManage },
  ];

  return (
    <QueryState
      isLoading={packages.isLoading}
      isError={packages.isError}
      error={packages.error}
      isEmpty={packages.data?.items.length === 0}
      emptyText={t('membership.empty')}
      onRetry={() => packages.refetch()}
    >
      <div className="space-y-4">
        <Table>
          <thead><tr><Th>{t('membership.field.package')}</Th><Th>{t('chung.trangThai')}</Th><Th>{t('membership.field.validUntil')}</Th></tr></thead>
          <tbody>
            {(packages.data?.items ?? []).map((membership) => (
              <tr key={membership.id} className={cn('cursor-pointer hover:bg-brand-tint', membership.id === effectiveSelectedId && 'bg-brand-soft')} onClick={() => { setSelectedId(membership.id); setTab('overview'); setUsagePage(1); }}>
                <Td><p className="font-medium">{membership.productName}</p><p className="text-xs text-muted">{membership.membershipNo}</p></Td>
                <Td><MembershipStatusPill status={membership.status} /></Td>
                <Td>{fmtDate(membership.validUntil)}</Td>
              </tr>
            ))}
          </tbody>
        </Table>

        {effectiveSelectedId ? (
          <QueryState isLoading={selected.isLoading} isError={selected.isError} error={selected.error} onRetry={() => selected.refetch()}>
            {selected.data ? (
              <div className="space-y-4">
                <div className="flex gap-1 overflow-x-auto border-b border-line">
                  {tabs.filter((item) => item.visible).map((item) => (
                    <button key={item.id} type="button" onClick={() => setTab(item.id)} className={cn('-mb-px shrink-0 border-b-2 px-3 py-2 text-sm', tab === item.id ? 'border-brand font-semibold text-brand-ink' : 'border-transparent text-muted hover:text-ink')}>{item.label}</button>
                  ))}
                </div>

                {tab === 'overview' ? <MembershipOverview membership={selected.data} eligibility={eligibility.data} eligibilityLoading={eligibility.isLoading} eligibilityError={eligibility.error} onRetryEligibility={() => eligibility.refetch()} /> : null}
                {tab === 'participants' ? <MembershipParticipants data={participants.data} isLoading={participants.isLoading} error={participants.error} onRetry={() => participants.refetch()} /> : null}
                {tab === 'entitlements' ? <MembershipEntitlements data={entitlements.data} branches={branches.data} isLoading={entitlements.isLoading || branches.isLoading} error={entitlements.error ?? branches.error} onRetry={() => { entitlements.refetch(); branches.refetch(); }} /> : null}
                {tab === 'usage' && canReadUsage ? <MembershipUsagePanel membershipId={selected.data.id} entitlements={entitlements.data ?? []} data={usage.data} page={usagePage} onPageChange={setUsagePage} isLoading={usage.isLoading || entitlements.isLoading} error={usage.error ?? entitlements.error} onRetry={() => { usage.refetch(); entitlements.refetch(); }} canAdjust={canAdjustUsage && eligibility.data?.allowedActions.adjustUsage?.allowed === true} /> : null}
                {tab === 'requests' && canManage ? <MembershipRequestsPanel membership={selected.data} eligibility={eligibility.data} freezes={freezes.data} freezesLoading={freezes.isLoading} freezesError={freezes.error} onRetryFreezes={() => freezes.refetch()} changes={changes.data?.items} changesLoading={changes.isLoading} changesError={changes.error} onRetryChanges={() => changes.refetch()} participants={participants.data ?? []} queryScope={queryScope} /> : null}
                {tab === 'assignments' && canManage ? <MembershipAssignmentsPanel membershipId={selected.data.id} assignments={assignments.data} employees={employees.data} isLoading={assignments.isLoading || employees.isLoading} error={assignments.error ?? employees.error} onRetry={() => { assignments.refetch(); employees.refetch(); }} canManage={canManage} /> : null}
              </div>
            ) : null}
          </QueryState>
        ) : null}
      </div>
    </QueryState>
  );
}
