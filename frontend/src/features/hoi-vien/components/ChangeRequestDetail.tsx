'use client';

import { useState } from 'react';
import { Check, Play, X } from 'lucide-react';
import { Button, ConfirmDialog, FormField, Pill } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDateTime, money } from '@/lib/format';
import { useApplyMembershipChange, useDecideMembershipChange } from '../hooks/useMembershipMutations';
import type { MembershipChangeRequest } from '../types';
import { MembershipStatusPill } from './MembershipStatusPill';
import { PhuLucPanel } from '@/features/hop-dong/components/PhuLucPanel';
import { HuyGoiHoanTien } from './HuyGoiHoanTien';
import { DonPhiYeuCauDong } from './DonPhiYeuCauDong';

function Row({ label, children }: { label: string; children: React.ReactNode }) {
  return <div className="grid grid-cols-[7rem_1fr] gap-2 py-1.5 text-sm"><span className="text-muted">{label}</span><span className="text-ink">{children}</span></div>;
}

type PendingAction = 'approve' | 'reject' | 'apply' | null;

export function ChangeRequestDetail({ request, onDone }: { request: MembershipChangeRequest; onDone: () => void }) {
  const t = useT();
  const decide = useDecideMembershipChange();
  const apply = useApplyMembershipChange();
  const [pendingAction, setPendingAction] = useState<PendingAction>(null);
  const [reason, setReason] = useState('');
  const action = pendingAction ? request.allowedActions[pendingAction] : undefined;
  const pending = decide.isPending || apply.isPending;

  return (
    <div className="space-y-5">
      <div className="flex items-center justify-between gap-2"><span className="font-semibold text-ink">{t(`membership.change.type.${request.requestType}`)}</span><MembershipStatusPill status={request.status} /></div>
      <div className="divide-y divide-line">
        <Row label={t('membership.management.requester')}>{request.requestedByName ?? '—'}</Row>
        <Row label={t('membership.management.requestedAt')}>{fmtDateTime(request.requestedAt)}</Row>
        <Row label={t('membership.management.effectiveAt')}>{fmtDateTime(request.effectiveAt)}</Row>
        <Row label={t('membership.field.reason')}>{request.reason}</Row>
        {request.cancelInitiator ? <Row label={t('dcGoi.huy.benKhoiXuong')}>{t(`dcGoi.huy.ben.${request.cancelInitiator}`)}</Row> : null}
        {request.requestType === 'transfer' ? <Row label={t('membership.change.transferFeeAmount')}>{request.transferFeeAmount === undefined ? '—' : money(Number(request.transferFeeAmount))}</Row> : null}
        {request.lyDoGiaHan ? <Row label={t('membership.giaHan.lyDo')}>{t(`membership.giaHan.lyDo.${request.lyDoGiaHan}`)}{request.soNgayGiaHan ? ` · ${t('membership.giaHan.soNgay', { so: request.soNgayGiaHan })}` : ''}</Row> : null}
        {request.phi ? <Row label={t('membership.phi.nhan')}><DonPhiYeuCauDong phi={request.phi} /></Row> : null}
        {request.phiNangCap ? <Row label={t('membership.phi.nangCap')}><DonPhiYeuCauDong phi={request.phiNangCap} /></Row> : null}
        {request.mienPhi ? <Row label={t('membership.phi.mienPhiNhan')}>{t('membership.phi.mienPhi')}</Row> : null}
        {request.transferFeeReason ? <Row label={t('membership.change.transferFeeReason')}>{request.transferFeeReason}</Row> : null}
        <Row label={t('membership.management.decision')}>{request.decidedByName ? `${request.decidedByName} · ${fmtDateTime(request.decidedAt)}` : '—'}</Row>
        <Row label={t('membership.management.result')}>{request.appliedAt ? fmtDateTime(request.appliedAt) : t('membership.management.notApplied')}</Row>
      </div>

      {/* Gia hạn / chuyển nhượng gói bán qua hợp đồng có phụ lục: ký ở đây, sau khi duyệt và
          trước khi áp dụng (backend chặn áp dụng khi phụ lục chưa ký). */}
      {request.requestType === 'transfer' || request.requestType === 'extension' ? (
        <PhuLucPanel changeRequestId={request.id} />
      ) : null}

      {request.preview ? (
        <div className="space-y-2 border-t border-line pt-4">
          <p className="text-sm font-semibold text-ink">{t('membership.management.impact')}</p>
          <div className="divide-y divide-line">
            {request.preview.proposedValidUntil ? <Row label={t('membership.field.validUntil')}>{fmtDateTime(request.preview.currentValidUntil)} → {fmtDateTime(request.preview.proposedValidUntil)}</Row> : request.preview.currentValidUntil ? <Row label={t('membership.field.validUntil')}>{fmtDateTime(request.preview.currentValidUntil)}</Row> : null}
            {request.preview.currentParticipantName || request.preview.proposedParticipantName ? <Row label={t('membership.tab.participants')}>{request.preview.currentParticipantName ?? '—'} → {request.preview.proposedParticipantName ?? '—'}</Row> : null}
            {/* Chỉ nâng cấp đổi gói (MEM-08); loại khác giữ nguyên gói — không vẽ "→ —". */}
            {request.requestType === 'upgrade' ? <Row label={t('membership.field.product')}>{request.preview.currentProductName ?? '—'} → {request.preview.proposedProductName ?? '—'}</Row> : request.preview.currentProductName ? <Row label={t('membership.field.product')}>{request.preview.currentProductName} <span className="text-muted">{t('membership.management.unchanged')}</span></Row> : null}
            {!request.preview.financeMasked && request.preview.remainingValue !== undefined ? <Row label={t('membership.management.remainingValue')}>{money(Number(request.preview.remainingValue))}</Row> : null}
            {!request.preview.financeMasked && request.preview.newPackagePrice !== undefined ? <Row label={t('membership.management.newPackagePrice')}>{money(Number(request.preview.newPackagePrice))}</Row> : null}
            {request.preview.priceDifference !== undefined && !request.preview.financeMasked ? <Row label={t('membership.management.priceDifference')}>{money(Number(request.preview.priceDifference))}</Row> : null}
          </div>
          {request.requestType === 'cancellation' ? <p className="text-xs text-muted">{t('membership.management.cancelRefundNote')}</p> : null}
          {request.preview.financeMasked ? <Pill>{t('membership.management.financeMasked')}</Pill> : null}
          {request.preview.impactPolicyBlocked ? <Pill tone="warn">{t('membership.change.impactPolicyBlocked')}</Pill> : null}
        </div>
      ) : null}

      {/* Đợt C: huỷ gói đã áp dụng → lập / theo dõi yêu cầu hoàn (PAY-09). */}
      <HuyGoiHoanTien request={request} />

      <div className="flex flex-wrap gap-2 border-t border-line pt-4">
        {request.allowedActions.approve?.allowed ? <Button size="sm" onClick={() => { setReason(''); setPendingAction('approve'); }}><Check className="h-4 w-4" />{t('membership.management.approve')}</Button> : null}
        {request.allowedActions.reject?.allowed ? <Button size="sm" variant="danger" onClick={() => { setReason(''); setPendingAction('reject'); }}><X className="h-4 w-4" />{t('membership.management.reject')}</Button> : null}
        {request.allowedActions.apply?.allowed ? <Button size="sm" variant="ghost" onClick={() => setPendingAction('apply')}><Play className="h-4 w-4" />{t('membership.management.apply')}</Button> : null}
      </div>

      <ConfirmDialog
        open={pendingAction !== null}
        onOpenChange={(open) => { if (!pending && !open) setPendingAction(null); }}
        title={pendingAction ? t(`membership.management.confirm.${pendingAction}`) : ''}
        description={action && !action.allowed ? t(`membership.reason.${action.reason ?? 'NO_PERMISSION'}`) : undefined}
        confirmLabel={pendingAction ? t(`membership.management.${pendingAction}`) : undefined}
        danger={pendingAction === 'reject'}
        pending={pending}
        onConfirm={() => {
          if (!pendingAction) return;
          if (pendingAction === 'reject' && reason.trim() === '') return;
          if (pendingAction === 'apply') {
            apply.mutate(request.id, { onSuccess: () => { setPendingAction(null); onDone(); } });
            return;
          }
          decide.mutate({ id: request.id, action: pendingAction, command: { reason: reason.trim() || undefined, expectedVersion: request.updatedAt } }, { onSuccess: () => { setPendingAction(null); onDone(); } });
        }}
      >
        {pendingAction === 'approve' || pendingAction === 'reject' ? <FormField label={t('membership.management.decisionReason')} htmlFor="change-decision-reason" required={pendingAction === 'reject'}><textarea id="change-decision-reason" className="field min-h-20" value={reason} onChange={(event) => setReason(event.target.value)} /></FormField> : null}
      </ConfirmDialog>
    </div>
  );
}
