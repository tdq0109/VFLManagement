'use client';

import { useRef, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Plus, X } from 'lucide-react';
import { Button, ConfirmDialog, Drawer, FormField, NhomChon, Pagination, QueryState, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { fmtDate, fmtDateTime } from '@/lib/format';
import { keys } from '@/lib/query/keys';
import { useTrangThaiUrl } from '@/lib/hooks/useTrangThaiUrl';
import { ChangeRequestDetail } from '@/features/hoi-vien/components/ChangeRequestDetail';
import { BaoLuuHanhDong, BaoLuuTrangThai } from '@/features/hoi-vien/components/BaoLuuHanhDong';
import { DonPhiYeuCauDong } from '@/features/hoi-vien/components/DonPhiYeuCauDong';
import { MembershipStatusPill } from '@/features/hoi-vien/components/MembershipStatusPill';
import { useCancelMembershipFreeze, useDecideMembershipChange } from '@/features/hoi-vien/hooks/useMembershipMutations';
import type { MembershipChangeRequest, MembershipFreeze } from '@/features/hoi-vien/types';
import { packageServicesApi } from './api';
import { PackageServiceCreate } from './PackageServiceCreate';
import type { PackageServiceKind, PackageServiceRow } from './types';

/* Transfers, upgrades and freezes of packages (15/12/2026: moved here from the package's Requests tab). */

type KindFilter = '' | PackageServiceKind;
const FILTERS: KindFilter[] = ['', 'transfer', 'upgrade', 'freeze'];

/** Last day of a freeze: it ends at 00:00 of the day after. */
function lastDay(endsAt: string): Date {
  return new Date(new Date(endsAt).getTime() - 1);
}

export function PackageServiceList() {
  const t = useT();
  const { current } = useLocationScope();
  const ds = useTrangThaiUrl({ phamVi: current, loc: { kind: '', pending: '' } });
  const kind = (FILTERS.includes(ds.loc.kind as KindFilter) ? ds.loc.kind : '') as KindFilter;
  const params = {
    locationId: current !== ALL_LOCATIONS ? current : undefined,
    kind: kind || undefined,
    pending: ds.loc.pending === '1',
    page: ds.trang,
    pageSize: ds.kichThuoc,
  };
  const list = useQuery({
    queryKey: keys.hoiVien.packageServices(params),
    queryFn: () => packageServicesApi.list(params),
  });
  const khung = useRef<HTMLDivElement>(null);
  const [creating, setCreating] = useState(false);
  const [open, setOpen] = useState<PackageServiceRow | null>(null);

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap items-center gap-3">
          <NhomChon
            aria-label={t('packageServices.kind')}
            value={kind}
            onChange={(v) => ds.doiLoc({ kind: v })}
            options={FILTERS.map((k) => ({ value: k, label: k ? t(`packageServices.kind.${k}`) : t('packageServices.all') }))}
          />
          <label className="flex items-center gap-2 text-sm">
            <input
              type="checkbox"
              checked={ds.loc.pending === '1'}
              onChange={(e) => ds.doiLoc({ pending: e.target.checked ? '1' : '' })}
            />
            {t('packageServices.pendingOnly')}
          </label>
        </div>
        <Button onClick={() => setCreating(true)}>
          <Plus className="h-4 w-4" aria-hidden />
          {t('packageServices.create')}
        </Button>
      </div>

      <div ref={khung} className="rounded-card border border-line bg-surface shadow-card">
        <QueryState
          kieu="bang"
          isLoading={list.isLoading}
          isError={list.isError}
          error={list.error}
          isEmpty={(list.data?.items ?? []).length === 0}
          emptyText={t('packageServices.empty')}
          onRetry={() => void list.refetch()}
        >
          <Table>
            <thead>
              <tr>
                <Th>{t('packageServices.kind')}</Th>
                <Th tieuDeThe>{t('packageServices.package')}</Th>
                <Th>{t('donPhi.khachHang')}</Th>
                <Th>{t('packageServices.detail')}</Th>
                <Th>{t('donPhi.trangThai')}</Th>
                <Th>{t('packageServices.createdAt')}</Th>
              </tr>
            </thead>
            <tbody>
              {(list.data?.items ?? []).map((r) => (
                <tr
                  key={`${r.kind}-${r.id}`}
                  tabIndex={0}
                  className="cursor-pointer border-b border-line align-top hover:bg-brand-tint"
                  onClick={() => setOpen(r)}
                  onKeyDown={(e) => {
                    if (e.key === 'Enter' || e.key === ' ') {
                      e.preventDefault();
                      setOpen(r);
                    }
                  }}
                >
                  <Td>{t(`packageServices.kind.${r.kind}`)}</Td>
                  <Td>
                    <span className="block font-mono text-xs">{r.membershipNo}</span>
                    <span className="block text-sm">{r.productName}</span>
                  </Td>
                  <Td>
                    <span className="block">{r.customerName ?? '—'}</span>
                    {r.customerPhone ? <span className="block text-xs text-muted">{r.customerPhone}</span> : null}
                  </Td>
                  <Td>
                    <RowSummary row={r} />
                  </Td>
                  <Td>
                    {r.freeze?.trangThaiBaoLuu ? (
                      <BaoLuuTrangThai freeze={r.freeze} />
                    ) : (
                      <MembershipStatusPill status={r.changeRequest?.status ?? r.freeze?.status ?? 'unknown'} />
                    )}
                  </Td>
                  <Td>{fmtDateTime(r.createdAt)}</Td>
                </tr>
              ))}
            </tbody>
          </Table>
        </QueryState>
      </div>
      {list.data ? (
        <Pagination
          page={list.data.page}
          pageCount={list.data.totalPages}
          onPageChange={ds.doiTrang}
          tongSo={list.data.total}
          kichThuoc={ds.kichThuoc}
          onKichThuoc={ds.doiKichThuoc}
          cuonToi={khung}
        />
      ) : null}

      <Drawer
        open={creating}
        onOpenChange={setCreating}
        title={t('packageServices.create')}
        description={t('packageServices.createHint')}
        size="lg"
        focusODau
      >
        {creating ? (
          <PackageServiceCreate
            initialKind={kind || undefined}
            onDone={() => {
              setCreating(false);
              void list.refetch();
            }}
          />
        ) : null}
      </Drawer>

      <Drawer
        open={open !== null}
        onOpenChange={(o) => {
          if (!o) setOpen(null);
        }}
        title={open ? `${t(`packageServices.kind.${open.kind}`)} · ${open.membershipNo}` : ''}
      >
        {open?.changeRequest ? (
          <ChangeDetail
            request={open.changeRequest}
            onDone={() => {
              setOpen(null);
              void list.refetch();
            }}
          />
        ) : open?.freeze ? (
          <FreezeDetail
            freeze={open.freeze}
            onDone={() => {
              setOpen(null);
              void list.refetch();
            }}
          />
        ) : null}
      </Drawer>
    </div>
  );
}

function RowSummary({ row }: { row: PackageServiceRow }) {
  if (row.freeze) {
    return (
      <span className="text-sm">
        {fmtDate(row.freeze.startsAt)} → {fmtDate(lastDay(row.freeze.endsAt))}
      </span>
    );
  }
  const p = row.changeRequest?.preview;
  if (row.kind === 'transfer' && p?.proposedParticipantName) {
    return <span className="text-sm">→ {p.proposedParticipantName}</span>;
  }
  if (row.kind === 'upgrade' && p?.proposedProductName) {
    return <span className="text-sm">→ {p.proposedProductName}</span>;
  }
  return <span className="text-sm text-muted">{row.changeRequest?.reason ?? '—'}</span>;
}

function ChangeDetail({ request, onDone }: { request: MembershipChangeRequest; onDone: () => void }) {
  const t = useT();
  const decide = useDecideMembershipChange();
  const [cancelling, setCancelling] = useState(false);
  const [reason, setReason] = useState('');

  return (
    <div className="space-y-4">
      <ChangeRequestDetail request={request} onDone={onDone} />
      {request.allowedActions.cancel?.allowed ? (
        <Button size="sm" variant="ghost" onClick={() => setCancelling(true)}>
          <X className="h-4 w-4" aria-hidden />
          {t('action.huy')}
        </Button>
      ) : null}
      <ConfirmDialog
        open={cancelling}
        onOpenChange={(o) => {
          if (!decide.isPending && !o) setCancelling(false);
        }}
        title={t('membership.change.cancelTitle')}
        confirmLabel={t('action.huy')}
        danger
        pending={decide.isPending}
        onConfirm={() =>
          decide.mutate(
            {
              id: request.id,
              action: 'cancel',
              command: { reason: reason.trim() || undefined, expectedVersion: request.updatedAt },
            },
            { onSuccess: onDone },
          )
        }
      >
        <FormField label={t('membership.field.reason')} htmlFor="ps-cancel-change-reason">
          <textarea
            id="ps-cancel-change-reason"
            className="field min-h-20"
            value={reason}
            onChange={(e) => setReason(e.target.value)}
          />
        </FormField>
      </ConfirmDialog>
    </div>
  );
}

function FreezeDetail({ freeze, onDone }: { freeze: MembershipFreeze; onDone: () => void }) {
  const t = useT();
  const cancel = useCancelMembershipFreeze();
  const [cancelling, setCancelling] = useState(false);
  const [reason, setReason] = useState('');

  return (
    <div className="space-y-3 text-sm">
      <div className="flex items-center justify-between gap-2">
        <span className="font-medium text-ink">
          {fmtDate(freeze.startsAt)} → {fmtDate(lastDay(freeze.endsAt))}
        </span>
        {freeze.trangThaiBaoLuu ? <BaoLuuTrangThai freeze={freeze} /> : <MembershipStatusPill status={freeze.status} />}
      </div>
      {freeze.theoBaoLuuId ? <p className="text-xs text-muted">{t('dcGoi.baoLuu.theoGoiHoiVien')}</p> : null}
      <p className="text-muted">{freeze.reason}</p>
      <p className="text-xs text-muted">
        {freeze.requestedByName ?? '—'} · {fmtDateTime(freeze.createdAt)}
      </p>
      {freeze.approvedByName ? (
        <p className="text-xs text-muted">
          {freeze.status === 'approved' ? t('membership.management.approve') : t('membership.management.decision')}:{' '}
          {freeze.approvedByName} · {fmtDateTime(freeze.approvedAt)}
        </p>
      ) : null}
      <DonPhiYeuCauDong phi={freeze.phi} />
      <BaoLuuHanhDong freeze={freeze} onXong={onDone} />
      {freeze.status === 'requested' || freeze.trangThaiBaoLuu === 'cho-bat-dau' ? (
        <Button size="sm" variant="ghost" onClick={() => setCancelling(true)}>
          <X className="h-4 w-4" aria-hidden />
          {t('action.huy')}
        </Button>
      ) : null}
      <ConfirmDialog
        open={cancelling}
        onOpenChange={(o) => {
          if (!cancel.isPending && !o) setCancelling(false);
        }}
        title={t('membership.freeze.cancelTitle')}
        confirmLabel={t('action.huy')}
        danger
        pending={cancel.isPending}
        onConfirm={() =>
          cancel.mutate({ freezeId: freeze.id, reason: reason.trim() || undefined }, { onSuccess: onDone })
        }
      >
        <FormField label={t('membership.field.reason')} htmlFor="ps-cancel-freeze-reason">
          <textarea
            id="ps-cancel-freeze-reason"
            className="field min-h-20"
            value={reason}
            onChange={(e) => setReason(e.target.value)}
          />
        </FormField>
      </ConfirmDialog>
    </div>
  );
}
