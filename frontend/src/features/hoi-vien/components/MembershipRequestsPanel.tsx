'use client';

import { useMemo, useState } from 'react';
import Link from 'next/link';
import { Send, X } from 'lucide-react';
import { Button, ConfirmDialog, Drawer, FormField, NgayGioInput, NgayInput, Pill, QueryState, VungNhap } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { fmtDate, fmtDateTime, money } from '@/lib/format';
import { useFeeQuote } from '../hooks/useMembershipQueries';
import {
  newMembershipCommandKey,
  useDecideMembershipChange,
  useSubmitMembershipChange,
} from '../hooks/useMembershipMutations';
import { ChangeRequestDetail } from './ChangeRequestDetail';
import { LY_DO_GIA_HAN_ORDER } from '../types';
import type {
  BenKhoiXuongHuy,
  LyDoGiaHan,
  MembershipChangeRequest,
  MembershipChangeType,
  MembershipEligibility,
  MembershipPackage,
} from '../types';
import { MembershipStatusPill } from './MembershipStatusPill';

/* Đợt C (MEM-05): ô ngày 'YYYY-MM-DD' → 00:00 giờ máy (giờ CLB) + `themNgay` ngày. Khoảng khoá
   lưu [ngày bắt đầu 00:00, ngày SAU ngày khoá cuối 00:00) — nên "đến hết ngày" cộng 1. */
function ngayIso(value: string, themNgay = 0): string | undefined {
  if (!value) return undefined;
  const date = new Date(`${value}T00:00:00`);
  if (Number.isNaN(date.getTime())) return undefined;
  date.setDate(date.getDate() + themNgay);
  return date.toISOString();
}

function homNay(): string {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

/* Lý do đợt C không nằm trong bộ membership.reason.* — dịch bằng khoá dcGoi. */
function lyDoKhongDuoc(t: (key: string) => string, reason?: string): string {
  if (reason === 'CANCEL_NOT_ALLOWED' || reason === 'NOT_FROZEN') return t(`dcGoi.lyDo.${reason}`);
  return t(`membership.reason.${reason ?? 'NOT_ELIGIBLE'}`);
}

function toIsoOffset(value: string): string | undefined {
  if (!value) return undefined;
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? undefined : date.toISOString();
}

/* 15/12/2026: transfer, upgrade and freeze are started on Bán hàng › Đơn phí dịch vụ (tab "goi"), not here. */
type PanelChangeType = Extract<MembershipChangeType, 'extension' | 'cancellation' | 'free_activation'>;
const CHANGE_TYPES: readonly PanelChangeType[] = ['extension', 'cancellation', 'free_activation'];
const MOVED_TYPES: readonly MembershipChangeType[] = ['transfer', 'upgrade'];

export function MembershipRequestsPanel({
  membership,
  eligibility,
  changes,
  changesLoading,
  changesError,
  onRetryChanges,
  queryScope,
}: {
  membership: MembershipPackage;
  eligibility?: MembershipEligibility;
  changes?: MembershipChangeRequest[];
  changesLoading: boolean;
  changesError?: unknown;
  onRetryChanges: () => void;
  queryScope: object;
}) {
  const t = useT();
  const changeMut = useSubmitMembershipChange();
  const decideMut = useDecideMembershipChange();
  const [showChange, setShowChange] = useState(false);
  const [selectedChangeType, setChangeType] = useState<PanelChangeType>('extension');
  /* Bug log #39: only PT packages can be extended. The panel is not remounted per package, so the
     selected type falls back to the first allowed one when extension is not allowed for this package. */
  const changeTypes = CHANGE_TYPES.filter((value) => value !== 'extension' || membership.productType === 'pt_package');
  const changeType: PanelChangeType = changeTypes.includes(selectedChangeType) ? selectedChangeType : 'cancellation';
  const [reason, setReason] = useState('');
  const [soNgay, setSoNgay] = useState('');
  const [effectiveAt, setEffectiveAt] = useState('');
  /* MEM-09 (QĐ11): lý do gia hạn bắt buộc; "mua-them" là gia hạn có phí — lập đơn phí khi duyệt. */
  const [lyDoGiaHan, setLyDoGiaHan] = useState<LyDoGiaHan | ''>('');
  /* Huỷ gói (MEM-10): bên khởi xướng + ngày hiệu lực (≥ hôm nay). */
  const [benKhoiXuong, setBenKhoiXuong] = useState<BenKhoiXuongHuy | ''>('');
  const [ngayHuy, setNgayHuy] = useState(homNay);
  const [changeKey, setChangeKey] = useState(() => newMembershipCommandKey('change'));
  const [cancelRequest, setCancelRequest] = useState<MembershipChangeRequest | null>(null);
  const [cancelReason, setCancelReason] = useState('');
  const [selectedRequest, setSelectedRequest] = useState<MembershipChangeRequest | null>(null);
  const ngayThem = Number(soNgay);
  const ngayHopLe = Number.isInteger(ngayThem) && ngayThem >= 1 && ngayThem <= 3650;
  const baoPhi = useFeeQuote(
    { membershipId: membership.id, type: 'extension', days: ngayHopLe ? ngayThem : undefined, reason: lyDoGiaHan || undefined },
    queryScope,
    showChange && changeType === 'extension',
  );
  const biChanPhi = Boolean(baoPhi.data?.lyDoKhongDuoc) || baoPhi.data?.thieuSanPhamPhi === true;
  const khungPhi = (
    <>
      {baoPhi.data?.lyDoKhongDuoc ? <p className="text-sm text-warn">{baoPhi.data.lyDoKhongDuoc}</p> : null}
      {baoPhi.data?.hanMoi ? <p className="text-sm text-muted">{t('membership.field.validUntil')}: {fmtDate(baoPhi.data.hanCu)} → <span className="font-semibold text-ink">{fmtDate(baoPhi.data.hanMoi)}</span></p> : null}
      {baoPhi.data?.phi != null ? <p className="text-sm font-semibold text-ink">{t('membership.xemPhi.tong')}: {money(baoPhi.data.phi)}</p> : null}
      {baoPhi.data?.thieuSanPhamPhi ? <p className="text-sm text-warn">{t('membership.xemPhi.thieuSanPham')}</p> : null}
    </>
  );
  const changeFields = changeMut.error instanceof ApiError ? changeMut.error.fieldErrors : {};
  const actionName = useMemo(() => ({
    extension: 'requestExtension',
    cancellation: 'requestCancellation',
    free_activation: 'requestFreeActivation',
  })[changeType], [changeType]);
  const changeAllowed = eligibility?.allowedActions[actionName];
  const hasVersion = membership.updatedAt !== undefined;
  const shownChanges = (changes ?? []).filter((c) => !MOVED_TYPES.includes(c.requestType));
  const typeReady =
    changeType === 'extension' ? ngayHopLe && lyDoGiaHan !== '' && !biChanPhi :
      changeType === 'cancellation' ? benKhoiXuong !== '' && ngayHuy >= homNay() : true;
  const changeReady = hasVersion && reason.trim() !== '' && typeReady && changeAllowed?.allowed === true;

  function changePayloadChanged() {
    setChangeKey(newMembershipCommandKey('change'));
  }

  function resetChange() {
    setShowChange(false);
    setReason('');
    setEffectiveAt('');
    setSoNgay('');
    setLyDoGiaHan('');
    setBenKhoiXuong('');
    setNgayHuy(homNay());
    setChangeKey(newMembershipCommandKey('change'));
    changeMut.reset();
  }

  return (
    <div className="space-y-5">
      <p className="text-sm text-muted">
        {t('packageServices.movedNote')}{' '}
        <Link href="/ban-hang/phi-dich-vu?tab=goi" className="font-semibold text-brand hover:underline">
          {t('packageServices.openScreen')}
        </Link>
      </p>

      <section className="space-y-3">
        <div className="flex items-center justify-between gap-2">
          <p className="text-sm font-semibold text-ink">{t('membership.change.title')}</p>
          <div className="flex gap-2">
            {eligibility?.allowedActions.requestCancellation?.allowed ? (
              <Button size="sm" variant="ghost" onClick={() => { setChangeType('cancellation'); changePayloadChanged(); setShowChange(true); }}><X className="h-4 w-4" />{t('dcGoi.huy.nut')}</Button>
            ) : null}
            <Button size="sm" variant="ghost" onClick={() => setShowChange((value) => !value)}><Send className="h-4 w-4" />{t('membership.change.create')}</Button>
          </div>
        </div>
        {showChange ? (
          <VungNhap className="space-y-3 border-b border-line pb-4">
            <FormField label={t('membership.change.type')} htmlFor="change-type" required>
              <select id="change-type" className="field" value={changeType} onChange={(event) => { setChangeType(event.target.value as PanelChangeType); changePayloadChanged(); }}>
                {changeTypes.map((value) => <option key={value} value={value}>{t(`membership.change.type.${value}`)}</option>)}
              </select>
            </FormField>
            {changeType === 'extension' ? <FormField label={t('membership.xemPhi.soNgay')} htmlFor="change-days" error={changeFields.extensionDays ?? changeFields.proposedValidUntil} required><input id="change-days" type="number" min={1} max={3650} step={1} inputMode="numeric" className="field" value={soNgay} onChange={(event) => { setSoNgay(event.target.value); changePayloadChanged(); }} /></FormField> : null}
            {changeType === 'extension' ? (
              <FormField label={t('membership.giaHan.lyDo')} htmlFor="change-extension-reason" error={changeFields.extensionReason} hint={lyDoGiaHan === 'mua-them' ? t('membership.giaHan.coPhiGoiY') : t('membership.giaHan.mienPhiGoiY')} required>
                <select id="change-extension-reason" className="field" value={lyDoGiaHan} onChange={(event) => { setLyDoGiaHan(event.target.value as LyDoGiaHan | ''); changePayloadChanged(); }}>
                  <option value="">{t('membership.giaHan.chonLyDo')}</option>
                  {LY_DO_GIA_HAN_ORDER.map((value) => <option key={value} value={value}>{t(`membership.giaHan.lyDo.${value}`)}</option>)}
                </select>
              </FormField>
            ) : null}
            {changeType === 'extension' ? khungPhi : null}
            {changeType === 'cancellation' ? <>
              <FormField label={t('dcGoi.huy.benKhoiXuong')} htmlFor="change-initiator" error={changeFields.cancelInitiator} required>
                <select id="change-initiator" className="field" value={benKhoiXuong} onChange={(event) => { setBenKhoiXuong(event.target.value as BenKhoiXuongHuy | ''); changePayloadChanged(); }}>
                  <option value="">{t('dcGoi.huy.chonBen')}</option>
                  <option value="khach">{t('dcGoi.huy.ben.khach')}</option>
                  <option value="clb">{t('dcGoi.huy.ben.clb')}</option>
                </select>
              </FormField>
              <FormField label={t('dcGoi.huy.ngayHieuLuc')} htmlFor="change-cancel-date" error={changeFields.effectiveAt} hint={t('dcGoi.huy.ngayHieuLucGoiY')} required>
                <NgayInput id="change-cancel-date" min={homNay()} className="field" value={ngayHuy} onChange={(event) => { setNgayHuy(event.target.value); changePayloadChanged(); }} />
              </FormField>
              <p className="text-xs text-muted">{t('dcGoi.huy.khongTuHoan')}</p>
            </> : changeType === 'extension' ? null : <FormField label={t('membership.change.effectiveAt')} htmlFor="change-effective"><NgayGioInput id="change-effective" className="field" value={effectiveAt} onChange={(event) => { setEffectiveAt(event.target.value); changePayloadChanged(); }} /></FormField>}
            <FormField label={t('membership.field.reason')} htmlFor="change-reason" error={changeFields.reason} required><textarea id="change-reason" className="field min-h-20" value={reason} onChange={(event) => { setReason(event.target.value); changePayloadChanged(); }} /></FormField>
            {!hasVersion ? <p className="text-xs text-warn">{t('membership.change.missingVersion')}</p> : null}
            {changeAllowed && !changeAllowed.allowed ? <p className="text-xs text-warn">{lyDoKhongDuoc(t, changeAllowed.reason)}</p> : null}
            <div className="flex justify-end gap-2"><Button size="sm" variant="ghost" onClick={resetChange}>{t('action.huy')}</Button><Button data-nut-luu size="sm" disabled={!changeReady || changeMut.isPending} onClick={() => {
              if (!membership.updatedAt) return;
              changeMut.mutate({ requestType: changeType, membershipId: membership.id, reason: reason.trim(), expectedVersion: membership.updatedAt, idempotencyKey: changeKey, effectiveAt: changeType === 'cancellation' ? (ngayHuy === homNay() ? undefined : ngayIso(ngayHuy)) : changeType === 'extension' ? undefined : toIsoOffset(effectiveAt), cancelInitiator: changeType === 'cancellation' && benKhoiXuong !== '' ? benKhoiXuong : undefined, extensionReason: changeType === 'extension' && lyDoGiaHan !== '' ? lyDoGiaHan : undefined, extensionDays: changeType === 'extension' ? ngayThem : undefined }, { onSuccess: resetChange });
            }}><Send className="h-4 w-4" />{t('action.gui')}</Button></div>
          </VungNhap>
        ) : null}
        <QueryState isLoading={changesLoading} isError={changesError != null} error={changesError} isEmpty={shownChanges.length === 0} emptyText={t('membership.change.empty')} onRetry={onRetryChanges}>
          <div className="divide-y divide-line">
            {shownChanges.map((request) => (
              <div
                key={request.id}
                role="button"
                tabIndex={0}
                className="space-y-1 rounded p-2 text-sm transition-colors hover:bg-brand-tint cursor-pointer"
                onClick={() => setSelectedRequest(request)}
                onKeyDown={(e) => {
                  if (e.key === 'Enter' || e.key === ' ') {
                    e.preventDefault();
                    setSelectedRequest(request);
                  }
                }}
              >
                <div className="flex items-center justify-between gap-2">
                  <span className="font-medium text-ink">{t(`membership.change.type.${request.requestType}`)}</span>
                  <MembershipStatusPill status={request.status} />
                </div>
                <p className="text-muted">{request.reason}</p>
                <p className="text-xs text-muted">{request.requestedByName ?? '—'} · {fmtDateTime(request.requestedAt)}</p>
                {request.decidedByName ? (
                  <p className="text-xs text-muted">
                    {t('membership.management.decision')}: {request.decidedByName} · {fmtDateTime(request.decidedAt)}
                    {request.decisionReason ? ` · ${request.decisionReason}` : ''}
                  </p>
                ) : null}
                {request.appliedAt ? (
                  <p className="text-xs text-ok">{t('membership.management.result')}: {fmtDateTime(request.appliedAt)}</p>
                ) : null}
                {request.preview ? (
                  <div className="space-y-0.5 border-t border-line/60 pt-1 text-xs text-muted">
                    {request.preview.proposedValidUntil ? (
                      <p>{t('membership.change.proposedValidUntil')}: {fmtDateTime(request.preview.proposedValidUntil)}</p>
                    ) : null}
                    {request.preview.proposedParticipantName ? (
                      <p>{t('membership.change.newCustomer')}: {request.preview.proposedParticipantName}</p>
                    ) : null}
                    {request.preview.proposedProductName ? (
                      <p>{t('membership.field.product')}: {request.preview.proposedProductName}</p>
                    ) : null}
                    {request.preview.priceDifference !== undefined && !request.preview.financeMasked ? (
                      <p>{t('membership.management.priceDifference')}: {money(Number(request.preview.priceDifference))}</p>
                    ) : null}
                  </div>
                ) : null}
                {request.preview?.impactPolicyBlocked ? <Pill tone="warn">{t('membership.change.impactPolicyBlocked')}</Pill> : null}
                {request.allowedActions.cancel?.allowed ? (
                  <div className="pt-1" onClick={(event) => event.stopPropagation()}>
                    <Button size="sm" variant="ghost" onClick={() => { setCancelRequest(request); setCancelReason(''); }}>
                      <X className="h-4 w-4" />{t('action.huy')}
                    </Button>
                  </div>
                ) : null}
              </div>
            ))}
          </div>
        </QueryState>
      </section>

      <Drawer
        open={selectedRequest !== null}
        onOpenChange={(open) => {
          if (!open) setSelectedRequest(null);
        }}
        title={t('membership.management.requestDetail')}
      >
        {selectedRequest ? (
          <ChangeRequestDetail
            request={selectedRequest}
            onDone={() => {
              setSelectedRequest(null);
              onRetryChanges();
            }}
          />
        ) : null}
      </Drawer>

      <ConfirmDialog
        open={cancelRequest !== null}
        onOpenChange={(open) => {
          if (!decideMut.isPending && !open) setCancelRequest(null);
        }}
        title={t('membership.change.cancelTitle')}
        confirmLabel={t('action.huy')}
        danger
        pending={decideMut.isPending}
        onConfirm={() => {
          if (!cancelRequest) return;
          decideMut.mutate(
            {
              id: cancelRequest.id,
              action: 'cancel',
              command: {
                reason: cancelReason.trim() || undefined,
                expectedVersion: cancelRequest.updatedAt,
              },
            },
            {
              onSuccess: () => {
                setCancelRequest(null);
                onRetryChanges();
              },
            },
          );
        }}
      >
        <FormField label={t('membership.field.reason')} htmlFor="cancel-change-reason">
          <textarea
            id="cancel-change-reason"
            className="field min-h-20"
            value={cancelReason}
            onChange={(event) => setCancelReason(event.target.value)}
          />
        </FormField>
      </ConfirmDialog>
    </div>
  );
}
