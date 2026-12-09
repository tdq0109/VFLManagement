'use client';

import { useState } from 'react';
import { ArrowLeft } from 'lucide-react';
import { useRouter, useSearchParams } from 'next/navigation';
import { Button, Card, Drawer, Pagination, QueryState, Table, Td, Th, ThanhTab } from '@/components/ui';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDate } from '@/lib/format';
import {
  useExpiringPackages,
  useMembershipAssignments,
  useMembershipChangeQueue,
  useMembershipChangeRequest,
  useMembershipEmployees,
  useMembershipPackage,
  useUnassignedPackages,
} from './hooks/useMembershipQueries';
import { useHoiVienPermissions } from './hooks/useHoiVienPermissions';
import type { MembershipChangeRequest, MembershipPackage } from './types';
import { ChangeRequestDetail } from './components/ChangeRequestDetail';
import { MembershipAssignmentsPanel } from './components/MembershipAssignmentsPanel';
import { MembershipStatusPill } from './components/MembershipStatusPill';
import { CaiDatGoiNut } from './components/CaiDatGoiNut';
import { BulkExtensionButton } from './components/BulkExtensionButton';

type Tab = 'queue' | 'unassigned' | 'expiring' | 'finance';

function PackageRows({ rows, onOpen }: { rows: MembershipPackage[]; onOpen: (id: string) => void }) {
  const t = useT();
  return (
    <Table>
      <thead><tr><Th>{t('membership.field.package')}</Th><Th>{t('chung.trangThai')}</Th><Th>{t('membership.field.validUntil')}</Th></tr></thead>
      <tbody>{rows.map((item) => <tr key={item.id} className="cursor-pointer hover:bg-brand-tint" onClick={() => onOpen(item.id)}><Td><p className="font-medium">{item.productName}</p><p className="text-xs text-muted">{item.membershipNo}</p></Td><Td><MembershipStatusPill status={item.status} /></Td><Td>{fmtDate(item.validUntil)}</Td></tr>)}</tbody>
    </Table>
  );
}

function AssignmentDrawer({ id, open, onClose, scope, canManage }: { id: string | null; open: boolean; onClose: () => void; scope: object; canManage: boolean }) {
  const t = useT();
  const detail = useMembershipPackage(id, scope);
  const assignments = useMembershipAssignments(id, scope, open && canManage);
  const employees = useMembershipEmployees(scope, open && canManage);
  return (
    <Drawer open={open} onOpenChange={(next) => { if (!next) onClose(); }} title={t('membership.assignment.title')}>
      <QueryState isLoading={detail.isLoading} isError={detail.isError} error={detail.error} onRetry={() => detail.refetch()}>
        {detail.data ? <div className="space-y-4"><div><p className="font-semibold text-ink">{detail.data.productName}</p><p className="text-sm text-muted">{detail.data.membershipNo}</p></div><MembershipAssignmentsPanel membershipId={detail.data.id} assignments={assignments.data} employees={employees.data} isLoading={assignments.isLoading || employees.isLoading} error={assignments.error ?? employees.error} onRetry={() => { assignments.refetch(); employees.refetch(); }} canManage={canManage} /></div> : null}
      </QueryState>
    </Drawer>
  );
}

export function MembershipManagementScreen() {
  const t = useT();
  const router = useRouter();
  const { current: locationScope } = useLocationScope();
  const permissions = useHoiVienPermissions(locationScope);
  const canManage = permissions.canManagePackage(locationScope);
  const canFinance = permissions.canReadFinance(locationScope);
  const [tab, setTab] = useState<Tab>('queue');
  const [queuePage, setQueuePage] = useState(1);
  const [status, setStatus] = useState('requested');
  const [selectedRequest, setSelectedRequest] = useState<MembershipChangeRequest | null>(null);
  const [role, setRole] = useState<'care_sale' | 'trainer'>('care_sale');
  const [unassignedPage, setUnassignedPage] = useState(1);
  const [withinDays, setWithinDays] = useState(30);
  const [expiringPage, setExpiringPage] = useState(1);
  const [selectedPackageId, setSelectedPackageId] = useState<string | null>(null);
  /* Mở từ chuông thông báo: ?requestId= → tab Hàng đợi + drawer đúng yêu cầu (FAIL-03). */
  const searchParams = useSearchParams();
  const requestIdParam = searchParams.get('requestId');
  const linkedRequest = useMembershipChangeRequest(requestIdParam, permissions.queryScope);
  const openRequest = selectedRequest ?? (requestIdParam ? linkedRequest.data ?? null : null);
  const closeRequest = () => {
    setSelectedRequest(null);
    if (requestIdParam) router.replace('/hoi-vien/quan-ly');
  };
  const queueParams = { page: queuePage, pageSize: 20, status: status || undefined };
  const queue = useMembershipChangeQueue(queueParams, permissions.queryScope, canManage && tab === 'queue');
  const unassigned = useUnassignedPackages(role, unassignedPage, permissions.queryScope, canManage && tab === 'unassigned');
  const expiring = useExpiringPackages(withinDays, expiringPage, permissions.queryScope, canManage && tab === 'expiring');
  const tabs: Array<{ id: Tab; label: string; visible: boolean }> = [
    { id: 'queue', label: t('membership.management.queue'), visible: canManage },
    { id: 'unassigned', label: t('membership.management.unassigned'), visible: canManage },
    { id: 'expiring', label: t('membership.management.expiring'), visible: canManage },
    { id: 'finance', label: t('membership.management.finance'), visible: canFinance },
  ];

  if (!canManage && !canFinance && !permissions.query.isLoading) {
    return <Card className="text-sm text-bad">{t('membership.management.noPermission')}</Card>;
  }

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap justify-between gap-2">
        <Button size="sm" variant="ghost" onClick={() => router.push('/hoi-vien')}><ArrowLeft className="h-4 w-4" />{t('membership.management.back')}</Button>
        <div className="flex flex-wrap gap-2">
          <BulkExtensionButton scope={permissions.queryScope} />
          <CaiDatGoiNut scope={permissions.queryScope} />
        </div>
      </div>
      <ThanhTab
        aria-label={t('membership.management.title')}
        value={tab}
        onChange={setTab}
        items={tabs.filter((item) => item.visible).map((item) => ({ id: item.id, label: item.label }))}
      />

      {tab === 'queue' && canManage ? <div className="space-y-3">
        <div className="flex flex-wrap gap-2"><select className="field w-auto min-w-44" aria-label={t('chung.trangThai')} value={status} onChange={(event) => { setStatus(event.target.value); setQueuePage(1); }}><option value="">{t('membership.management.allStatuses')}</option>{['requested', 'approved', 'rejected', 'cancelled', 'applied'].map((value) => <option key={value} value={value}>{t(`membership.status.${value}`)}</option>)}</select></div>
        <QueryState isLoading={queue.isLoading} isError={queue.isError} error={queue.error} isEmpty={queue.data?.items.length === 0} emptyText={t('membership.management.emptyQueue')} onRetry={() => queue.refetch()}>
          <div className="space-y-3"><Table><thead><tr><Th>{t('membership.management.type')}</Th><Th>{t('membership.management.requester')}</Th><Th>{t('membership.management.requestedAt')}</Th><Th>{t('chung.trangThai')}</Th></tr></thead><tbody>{(queue.data?.items ?? []).map((request) => <tr key={request.id} className="cursor-pointer hover:bg-brand-tint" onClick={() => setSelectedRequest(request)}><Td>{t(`membership.change.type.${request.requestType}`)}</Td><Td>{request.requestedByName ?? '—'}</Td><Td>{fmtDate(request.requestedAt)}</Td><Td><MembershipStatusPill status={request.status} /></Td></tr>)}</tbody></Table><Pagination page={queuePage} pageCount={queue.data?.totalPages ?? 0} onPageChange={setQueuePage} tongSo={queue.data?.total} kichThuoc={queue.data?.pageSize} /></div>
        </QueryState>
      </div> : null}

      {tab === 'unassigned' && canManage ? <div className="space-y-3"><select className="field w-auto min-w-44" aria-label={t('membership.assignment.role')} value={role} onChange={(event) => { setRole(event.target.value as 'care_sale' | 'trainer'); setUnassignedPage(1); }}><option value="care_sale">{t('membership.assignment.careSale')}</option><option value="trainer">{t('membership.assignment.trainer')}</option></select><QueryState isLoading={unassigned.isLoading} isError={unassigned.isError} error={unassigned.error} isEmpty={unassigned.data?.items.length === 0} emptyText={t('membership.management.emptyUnassigned')} onRetry={() => unassigned.refetch()}><div className="space-y-3"><PackageRows rows={unassigned.data?.items ?? []} onOpen={setSelectedPackageId} /><Pagination page={unassignedPage} pageCount={unassigned.data?.totalPages ?? 0} onPageChange={setUnassignedPage} tongSo={unassigned.data?.total} kichThuoc={unassigned.data?.pageSize} /></div></QueryState></div> : null}

      {tab === 'expiring' && canManage ? <div className="space-y-3"><label className="flex items-center gap-2 text-sm text-ink">{t('membership.management.withinDays')}<input type="number" min="1" max="365" className="field w-24" value={withinDays} onChange={(event) => { setWithinDays(Math.max(1, Number(event.target.value) || 1)); setExpiringPage(1); }} /></label><QueryState isLoading={expiring.isLoading} isError={expiring.isError} error={expiring.error} isEmpty={expiring.data?.items.length === 0} emptyText={t('membership.management.emptyExpiring')} onRetry={() => expiring.refetch()}><div className="space-y-3"><PackageRows rows={expiring.data?.items ?? []} onOpen={setSelectedPackageId} /><Pagination page={expiringPage} pageCount={expiring.data?.totalPages ?? 0} onPageChange={setExpiringPage} tongSo={expiring.data?.total} kichThuoc={expiring.data?.pageSize} /></div></QueryState></div> : null}

      {tab === 'finance' && canFinance ? <Card className="text-sm text-muted">{t('membership.management.financeUnavailable')}</Card> : null}

      <Drawer open={openRequest !== null} onOpenChange={(open) => { if (!open) closeRequest(); }} title={t('membership.management.requestDetail')}>{openRequest ? <ChangeRequestDetail request={openRequest} onDone={() => { closeRequest(); queue.refetch(); }} /> : null}</Drawer>
      <AssignmentDrawer id={selectedPackageId} open={selectedPackageId !== null} onClose={() => setSelectedPackageId(null)} scope={permissions.queryScope} canManage={canManage && locationScope !== ALL_LOCATIONS ? permissions.canManagePackage(locationScope) : canManage} />
    </div>
  );
}
