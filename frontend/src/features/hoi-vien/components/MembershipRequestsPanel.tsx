'use client';

import { useMemo, useState } from 'react';
import { Snowflake, Send, X } from 'lucide-react';
import { Button, ConfirmDialog, Drawer, FormField, NgayGioInput, NgayInput, Pill, QueryState, VungNhap } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { fmtDate, fmtDateTime, money } from '@/lib/format';
import { useCustomerOptions, useFeeQuote, useUpgradeOptions } from '../hooks/useMembershipQueries';
import {
  newMembershipCommandKey,
  useCancelMembershipFreeze,
  useDecideMembershipChange,
  useSubmitMembershipChange,
  useSubmitMembershipFreeze,
} from '../hooks/useMembershipMutations';
import { ChangeRequestDetail } from './ChangeRequestDetail';
import { BaoLuuHanhDong, BaoLuuTrangThai } from './BaoLuuHanhDong';
import { DonPhiYeuCauDong } from './DonPhiYeuCauDong';
import { LY_DO_GIA_HAN_ORDER } from '../types';
import type {
  BenKhoiXuongHuy,
  LyDoGiaHan,
  MembershipChangeRequest,
  MembershipChangeType,
  MembershipEligibility,
  MembershipFreeze,
  MembershipPackage,
  MembershipParticipant,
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

const CHANGE_TYPES: readonly MembershipChangeType[] = ['extension', 'transfer', 'upgrade', 'cancellation', 'free_activation'];

export function MembershipRequestsPanel({
  membership,
  eligibility,
  freezes,
  freezesLoading,
  freezesError,
  onRetryFreezes,
  changes,
  changesLoading,
  changesError,
  onRetryChanges,
  participants,
  queryScope,
}: {
  membership: MembershipPackage;
  eligibility?: MembershipEligibility;
  freezes?: MembershipFreeze[];
  freezesLoading: boolean;
  freezesError?: unknown;
  onRetryFreezes: () => void;
  changes?: MembershipChangeRequest[];
  changesLoading: boolean;
  changesError?: unknown;
  onRetryChanges: () => void;
  participants: MembershipParticipant[];
  queryScope: object;
}) {
  const t = useT();
  const freezeMut = useSubmitMembershipFreeze();
  const cancelFreezeMut = useCancelMembershipFreeze();
  const changeMut = useSubmitMembershipChange();
  const decideMut = useDecideMembershipChange();
  const [showFreeze, setShowFreeze] = useState(false);
  const [freezeFrom, setFreezeFrom] = useState('');
  const [freezeTo, setFreezeTo] = useState('');
  const [freezeReason, setFreezeReason] = useState('');
  const [freezeKey, setFreezeKey] = useState(() => newMembershipCommandKey('freeze'));
  const [cancelFreezeItem, setCancelFreezeItem] = useState<MembershipFreeze | null>(null);
  const [cancelFreezeReason, setCancelFreezeReason] = useState('');
  const [showChange, setShowChange] = useState(false);
  const [selectedChangeType, setChangeType] = useState<MembershipChangeType>('extension');
  /* Bug log #39: only PT packages can be extended. The panel is not remounted per package, so the
     selected type falls back to transfer when extension is not allowed for this package. */
  const changeTypes = CHANGE_TYPES.filter((value) => value !== 'extension' || membership.productType === 'pt_package');
  const changeType: MembershipChangeType = changeTypes.includes(selectedChangeType) ? selectedChangeType : 'transfer';
  const [reason, setReason] = useState('');
  const [soNgay, setSoNgay] = useState('');
  const [effectiveAt, setEffectiveAt] = useState('');
  /* MEM-09 (QĐ11): lý do gia hạn bắt buộc; "mua-them" là gia hạn có phí — lập đơn phí khi duyệt. */
  const [lyDoGiaHan, setLyDoGiaHan] = useState<LyDoGiaHan | ''>('');
  const [oldParticipantId, setOldParticipantId] = useState('');
  const [newCustomerId, setNewCustomerId] = useState('');
  /* P05 (25/09): người nhận có thể là NGƯỜI MỚI chưa có hồ sơ, hoặc hội viên đã hết hạn gói. */
  const [nguoiNhanMoi, setNguoiNhanMoi] = useState(false);
  const [moiHoTen, setMoiHoTen] = useState('');
  const [moiSdt, setMoiSdt] = useState('');
  const [moiNgaySinh, setMoiNgaySinh] = useState('');
  const [transferFeeAmount, setTransferFeeAmount] = useState('');
  const [transferFeeReason, setTransferFeeReason] = useState('');
  const [customerSearch, setCustomerSearch] = useState('');
  const [targetProductVersionId, setTargetProductVersionId] = useState('');
  /* Huỷ gói (MEM-10): bên khởi xướng + ngày hiệu lực (≥ hôm nay). */
  const [benKhoiXuong, setBenKhoiXuong] = useState<BenKhoiXuongHuy | ''>('');
  const [ngayHuy, setNgayHuy] = useState(homNay);
  const [changeKey, setChangeKey] = useState(() => newMembershipCommandKey('change'));
  const [cancelRequest, setCancelRequest] = useState<MembershipChangeRequest | null>(null);
  const [cancelReason, setCancelReason] = useState('');
  const [selectedRequest, setSelectedRequest] = useState<MembershipChangeRequest | null>(null);
  const customerOptions = useCustomerOptions(customerSearch, queryScope, changeType === 'transfer' && showChange);
  const upgradeOptions = useUpgradeOptions(membership.id, queryScope, changeType === 'upgrade' && showChange);
  const goiDich = upgradeOptions.data?.goi.find((g) => g.versionId === targetProductVersionId);
  const ngayThem = Number(soNgay);
  const ngayHopLe = Number.isInteger(ngayThem) && ngayThem >= 1 && ngayThem <= 3650;
  const phiChuyen = Number(transferFeeAmount || '0');
  const baoPhi = useFeeQuote(
    changeType === 'transfer'
      ? { membershipId: membership.id, type: 'transfer', amount: phiChuyen > 0 ? transferFeeAmount : undefined }
      : { membershipId: membership.id, type: 'extension', days: ngayHopLe ? ngayThem : undefined, reason: lyDoGiaHan || undefined },
    queryScope,
    showChange && (changeType === 'extension' || changeType === 'transfer'),
  );
  /* 15/12/2026: one of the package's free transfers — no fee, the fee field is hidden. */
  const chuyenMienPhi = changeType === 'transfer' && baoPhi.data?.free === true;
  const biChanPhi = Boolean(baoPhi.data?.lyDoKhongDuoc) || baoPhi.data?.thieuSanPhamPhi === true;
  const khungPhi = (
    <>
      {baoPhi.data?.lyDoKhongDuoc ? <p className="text-sm text-warn">{baoPhi.data.lyDoKhongDuoc}</p> : null}
      {baoPhi.data?.hanMoi ? <p className="text-sm text-muted">{t('membership.field.validUntil')}: {fmtDate(baoPhi.data.hanCu)} → <span className="font-semibold text-ink">{fmtDate(baoPhi.data.hanMoi)}</span></p> : null}
      {chuyenMienPhi ? <p className="text-sm font-semibold text-ok">{t('membership.xemPhi.mienPhi')}</p> : null}
      {baoPhi.data?.phi != null ? <p className="text-sm font-semibold text-ink">{t('membership.xemPhi.tong')}: {money(baoPhi.data.phi)}</p> : null}
      {baoPhi.data?.thieuSanPhamPhi ? <p className="text-sm text-warn">{t('membership.xemPhi.thieuSanPham')}</p> : null}
    </>
  );
  const freezeFields = freezeMut.error instanceof ApiError ? freezeMut.error.fieldErrors : {};
  const changeFields = changeMut.error instanceof ApiError ? changeMut.error.fieldErrors : {};
  const freezeAllowed = eligibility?.allowedActions.freeze;
  const actionName = useMemo(() => ({
    extension: 'requestExtension',
    transfer: 'requestTransfer',
    upgrade: 'requestUpgrade',
    cancellation: 'requestCancellation',
    free_activation: 'requestFreeActivation',
  })[changeType], [changeType]);
  const changeAllowed = eligibility?.allowedActions[actionName];
  const hasVersion = membership.updatedAt !== undefined;
  const typeReady =
    changeType === 'extension' ? ngayHopLe && lyDoGiaHan !== '' && !biChanPhi :
      changeType === 'transfer' ? oldParticipantId !== ''
        && (nguoiNhanMoi ? moiHoTen.trim() !== '' : newCustomerId !== '')
        && (chuyenMienPhi || phiChuyen === 0 || (transferFeeReason.trim() !== '' && !biChanPhi)) :
        changeType === 'upgrade' ? goiDich !== undefined :
          changeType === 'cancellation' ? benKhoiXuong !== '' && ngayHuy >= homNay() : true;
  const changeReady = hasVersion && reason.trim() !== '' && typeReady && changeAllowed?.allowed === true;

  function changePayloadChanged() {
    setChangeKey(newMembershipCommandKey('change'));
  }

  function resetFreeze() {
    setShowFreeze(false);
    setFreezeFrom('');
    setFreezeTo('');
    setFreezeReason('');
    setFreezeKey(newMembershipCommandKey('freeze'));
    freezeMut.reset();
  }

  function resetChange() {
    setShowChange(false);
    setReason('');
    setEffectiveAt('');
    setSoNgay('');
    setLyDoGiaHan('');
    setOldParticipantId('');
    setNewCustomerId('');
    setNguoiNhanMoi(false);
    setMoiHoTen('');
    setMoiSdt('');
    setMoiNgaySinh('');
    setTransferFeeAmount('');
    setTransferFeeReason('');
    setCustomerSearch('');
    setTargetProductVersionId('');
    setBenKhoiXuong('');
    setNgayHuy(homNay());
    setChangeKey(newMembershipCommandKey('change'));
    changeMut.reset();
  }

  return (
    <div className="space-y-5">
      <section className="space-y-3">
        <div className="flex items-center justify-between gap-2">
          <p className="text-sm font-semibold text-ink">{t('membership.freeze.title')}</p>
          {freezeAllowed ? (
            <Button size="sm" variant="ghost" disabled={!freezeAllowed.allowed} title={!freezeAllowed.allowed ? lyDoKhongDuoc(t, freezeAllowed.reason ?? 'NOT_ACTIVE') : undefined} onClick={() => setShowFreeze((value) => !value)}>
              <Snowflake className="h-4 w-4" />{t('membership.freeze.create')}
            </Button>
          ) : null}
        </div>
        {showFreeze ? (
          <VungNhap className="space-y-3 border-b border-line pb-4">
            <FormField label={t('chung.tuNgay')} htmlFor="freeze-from" error={freezeFields.freezeFrom} required>
              <NgayInput id="freeze-from" min={homNay()} className="field" value={freezeFrom} onChange={(event) => { setFreezeFrom(event.target.value); setFreezeKey(newMembershipCommandKey('freeze')); }} />
            </FormField>
            <FormField label={t('dcGoi.baoLuu.denHetNgay')} htmlFor="freeze-to" error={freezeFields.freezeTo} hint={t('dcGoi.baoLuu.luat')} required>
              <NgayInput id="freeze-to" min={freezeFrom || homNay()} className="field" value={freezeTo} onChange={(event) => { setFreezeTo(event.target.value); setFreezeKey(newMembershipCommandKey('freeze')); }} />
            </FormField>
            <FormField label={t('membership.field.reason')} htmlFor="freeze-reason" error={freezeFields.reason} required>
              <textarea id="freeze-reason" className="field min-h-20" value={freezeReason} onChange={(event) => { setFreezeReason(event.target.value); setFreezeKey(newMembershipCommandKey('freeze')); }} />
            </FormField>
            <div className="flex justify-end gap-2">
              <Button size="sm" variant="ghost" onClick={resetFreeze}>{t('action.huy')}</Button>
              <Button data-nut-luu size="sm" disabled={!freezeFrom || !freezeTo || !freezeReason.trim() || freezeMut.isPending} onClick={() => {
                const from = ngayIso(freezeFrom);
                const to = ngayIso(freezeTo, 1);
                if (!from || !to) return;
                freezeMut.mutate({ id: membership.id, command: { freezeFrom: from, freezeTo: to, reason: freezeReason.trim(), idempotencyKey: freezeKey } }, { onSuccess: resetFreeze });
              }}><Send className="h-4 w-4" />{t('action.gui')}</Button>
            </div>
          </VungNhap>
        ) : null}
        <QueryState isLoading={freezesLoading} isError={freezesError != null} error={freezesError} isEmpty={freezes?.length === 0} emptyText={t('membership.freeze.empty')} onRetry={onRetryFreezes}>
          <div className="divide-y divide-line">
            {(freezes ?? []).map((freeze) => (
              <div key={freeze.id} className="space-y-1 py-3 text-sm">
                <div className="flex items-center justify-between gap-2">
                  <span className="font-medium text-ink">{fmtDate(freeze.startsAt)} → {fmtDate(new Date(new Date(freeze.endsAt).getTime() - 1))}</span>
                  {freeze.trangThaiBaoLuu ? <BaoLuuTrangThai freeze={freeze} /> : <MembershipStatusPill status={freeze.status} />}
                </div>
                {freeze.theoBaoLuuId ? <p className="text-xs text-muted">{t('dcGoi.baoLuu.theoGoiHoiVien')}</p> : null}
                <p className="text-muted">{freeze.reason}</p>
                <p className="text-xs text-muted">{freeze.requestedByName ?? '—'} · {fmtDateTime(freeze.createdAt)}</p>
                {freeze.approvedByName ? (
                  <p className="text-xs text-muted">
                    {freeze.status === 'approved' ? t('membership.management.approve') : t('membership.management.decision')}: {freeze.approvedByName} · {fmtDateTime(freeze.approvedAt)}
                  </p>
                ) : null}
                <DonPhiYeuCauDong phi={freeze.phi} />
                <BaoLuuHanhDong freeze={freeze} onXong={onRetryFreezes} />
                {freeze.status === 'requested' || freeze.trangThaiBaoLuu === 'cho-bat-dau' ? (
                  <Button size="sm" variant="ghost" onClick={() => { setCancelFreezeItem(freeze); setCancelFreezeReason(''); }}>
                    <X className="h-4 w-4" />{t('action.huy')}
                  </Button>
                ) : null}
              </div>
            ))}
          </div>
        </QueryState>
      </section>

      <section className="space-y-3 border-t border-line pt-4">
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
              <select id="change-type" className="field" value={changeType} onChange={(event) => { setChangeType(event.target.value as MembershipChangeType); changePayloadChanged(); }}>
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
            {changeType === 'transfer' ? <>
              <FormField label={t('membership.change.oldParticipant')} htmlFor="change-old-participant" error={changeFields.oldParticipantId} required><select id="change-old-participant" className="field" value={oldParticipantId} onChange={(event) => { setOldParticipantId(event.target.value); changePayloadChanged(); }}><option value="">{t('membership.change.chooseParticipant')}</option>{participants.map((participant) => <option key={participant.id} value={participant.id}>{participant.customerName}</option>)}</select></FormField>
              <label className="flex items-center gap-2 text-sm">
                <input type="checkbox" checked={nguoiNhanMoi} onChange={(event) => { setNguoiNhanMoi(event.target.checked); changePayloadChanged(); }} />
                {t('membership.change.nguoiNhanMoi')}
              </label>
              <p className="text-xs text-muted">{t('membership.change.nguoiNhanLuat')}</p>
              {nguoiNhanMoi ? <>
                <FormField label={t('chung.hoTen')} htmlFor="change-moi-ten" error={changeFields['newRecipient.fullName']} required><input id="change-moi-ten" className="field" value={moiHoTen} onChange={(event) => { setMoiHoTen(event.target.value); changePayloadChanged(); }} /></FormField>
                <FormField label={t('chung.dienThoai')} htmlFor="change-moi-sdt" error={changeFields['newRecipient.phone']}><input id="change-moi-sdt" className="field" inputMode="tel" value={moiSdt} onChange={(event) => { setMoiSdt(event.target.value); changePayloadChanged(); }} /></FormField>
                <FormField label={t('chung.ngaySinh')} htmlFor="change-moi-ns"><NgayInput id="change-moi-ns" className="field" value={moiNgaySinh} onChange={(event) => { setMoiNgaySinh(event.target.value); changePayloadChanged(); }} /></FormField>
              </> : <>
                <FormField label={t('membership.change.findCustomer')} htmlFor="change-customer-search"><input id="change-customer-search" className="field" value={customerSearch} onChange={(event) => setCustomerSearch(event.target.value)} /></FormField>
                <QueryState isLoading={customerOptions.isLoading} isError={customerOptions.isError} error={customerOptions.error} onRetry={() => customerOptions.refetch()}><FormField label={t('membership.change.newCustomer')} htmlFor="change-new-customer" error={changeFields.newCustomerId} required><select id="change-new-customer" className="field" value={newCustomerId} onChange={(event) => { setNewCustomerId(event.target.value); changePayloadChanged(); }}><option value="">{t('membership.change.chooseCustomer')}</option>{(customerOptions.data ?? []).map((customer) => <option key={customer.id} value={customer.id}>{customer.customerCode} · {customer.fullName}</option>)}</select></FormField></QueryState>
              </>}
              {chuyenMienPhi ? null : <FormField label={t('membership.change.transferFeeAmount')} htmlFor="change-transfer-fee" error={changeFields.transferFeeAmount} hint={t('membership.change.transferFeeHint')}><input id="change-transfer-fee" type="number" min="0" step="1000" className="field" value={transferFeeAmount} onChange={(event) => { setTransferFeeAmount(event.target.value); changePayloadChanged(); }} /></FormField>}
              {!chuyenMienPhi && Number(transferFeeAmount || '0') > 0 ? <FormField label={t('membership.change.transferFeeReason')} htmlFor="change-transfer-fee-reason" error={changeFields.transferFeeReason} required><input id="change-transfer-fee-reason" className="field" value={transferFeeReason} onChange={(event) => { setTransferFeeReason(event.target.value); changePayloadChanged(); }} /></FormField> : null}
              {phiChuyen > 0 ? khungPhi : null}
            </> : null}
            {changeType === 'upgrade' ? (
              <QueryState isLoading={upgradeOptions.isLoading} isError={upgradeOptions.isError} error={upgradeOptions.error} onRetry={() => upgradeOptions.refetch()}>
                {upgradeOptions.data?.lyDoKhongDuoc ? <p className="text-sm text-warn">{upgradeOptions.data.lyDoKhongDuoc}</p> : (
                  <>
                    <p className="text-sm text-muted">
                      {t('membership.management.remainingValue')}: {money(upgradeOptions.data?.giaTriConLai ?? 0)}
                      {upgradeOptions.data?.buoiConLai != null ? ` (${upgradeOptions.data.buoiConLai} ${t('membership.nangCap.buoi')})` : ''}
                    </p>
                    <FormField label={t('membership.nangCap.goiDich')} htmlFor="change-target-version" error={changeFields.targetProductVersionId} hint={t('membership.nangCap.luat')} required>
                      <select id="change-target-version" className="field" value={targetProductVersionId} onChange={(event) => { setTargetProductVersionId(event.target.value); changePayloadChanged(); }}>
                        <option value="">{upgradeOptions.data?.goi.length === 0 ? t('membership.nangCap.khongCoGoi') : t('membership.nangCap.chonGoi')}</option>
                        {(upgradeOptions.data?.goi ?? []).map((g) => <option key={g.versionId} value={g.versionId}>{g.ten} · {money(g.gia)}</option>)}
                      </select>
                    </FormField>
                    {goiDich ? <p className="text-sm font-semibold text-ink">{t('membership.management.priceDifference')}: {money(goiDich.tienBu)}</p> : null}
                  </>
                )}
              </QueryState>
            ) : null}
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
            </> : changeType === 'upgrade' || changeType === 'extension' ? null : <FormField label={t('membership.change.effectiveAt')} htmlFor="change-effective"><NgayGioInput id="change-effective" className="field" value={effectiveAt} onChange={(event) => { setEffectiveAt(event.target.value); changePayloadChanged(); }} /></FormField>}
            <FormField label={t('membership.field.reason')} htmlFor="change-reason" error={changeFields.reason} required><textarea id="change-reason" className="field min-h-20" value={reason} onChange={(event) => { setReason(event.target.value); changePayloadChanged(); }} /></FormField>
            {!hasVersion ? <p className="text-xs text-warn">{t('membership.change.missingVersion')}</p> : null}
            {changeAllowed && !changeAllowed.allowed ? <p className="text-xs text-warn">{lyDoKhongDuoc(t, changeAllowed.reason)}</p> : null}
            <div className="flex justify-end gap-2"><Button size="sm" variant="ghost" onClick={resetChange}>{t('action.huy')}</Button><Button data-nut-luu size="sm" disabled={!changeReady || changeMut.isPending} onClick={() => {
              if (!membership.updatedAt) return;
              changeMut.mutate({ requestType: changeType, membershipId: membership.id, reason: reason.trim(), expectedVersion: membership.updatedAt, idempotencyKey: changeKey, effectiveAt: changeType === 'cancellation' ? (ngayHuy === homNay() ? undefined : ngayIso(ngayHuy)) : changeType === 'upgrade' || changeType === 'extension' ? undefined : toIsoOffset(effectiveAt), cancelInitiator: changeType === 'cancellation' && benKhoiXuong !== '' ? benKhoiXuong : undefined, extensionReason: changeType === 'extension' && lyDoGiaHan !== '' ? lyDoGiaHan : undefined, extensionDays: changeType === 'extension' ? ngayThem : undefined, newCustomerId: changeType === 'transfer' && nguoiNhanMoi ? undefined : newCustomerId || undefined, newRecipient: changeType === 'transfer' && nguoiNhanMoi ? { fullName: moiHoTen.trim(), phone: moiSdt.trim() || undefined, dateOfBirth: moiNgaySinh || undefined } : undefined, oldParticipantId: oldParticipantId || undefined, targetProductVersionId: changeType === 'upgrade' ? targetProductVersionId : undefined, transferFeeAmount: changeType === 'transfer' && !chuyenMienPhi && transferFeeAmount !== '' ? transferFeeAmount : undefined, transferFeeReason: changeType === 'transfer' && !chuyenMienPhi && transferFeeReason.trim() !== '' ? transferFeeReason.trim() : undefined }, { onSuccess: resetChange });
            }}><Send className="h-4 w-4" />{t('action.gui')}</Button></div>
          </VungNhap>
        ) : null}
        <QueryState isLoading={changesLoading} isError={changesError != null} error={changesError} isEmpty={changes?.length === 0} emptyText={t('membership.change.empty')} onRetry={onRetryChanges}>
          <div className="divide-y divide-line">
            {(changes ?? []).map((request) => (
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
        open={cancelFreezeItem !== null}
        onOpenChange={(open) => {
          if (!cancelFreezeMut.isPending && !open) setCancelFreezeItem(null);
        }}
        title={t('membership.freeze.cancelTitle')}
        confirmLabel={t('action.huy')}
        danger
        pending={cancelFreezeMut.isPending}
        onConfirm={() => {
          if (!cancelFreezeItem) return;
          cancelFreezeMut.mutate(
            { freezeId: cancelFreezeItem.id, reason: cancelFreezeReason.trim() || undefined },
            {
              onSuccess: () => {
                setCancelFreezeItem(null);
                onRetryFreezes();
              },
            },
          );
        }}
      >
        <FormField label={t('membership.field.reason')} htmlFor="cancel-freeze-reason">
          <textarea
            id="cancel-freeze-reason"
            className="field min-h-20"
            value={cancelFreezeReason}
            onChange={(event) => setCancelFreezeReason(event.target.value)}
          />
        </FormField>
      </ConfirmDialog>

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
