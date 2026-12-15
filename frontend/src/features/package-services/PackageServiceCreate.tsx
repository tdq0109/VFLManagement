'use client';

import { useRef, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Send } from 'lucide-react';
import { Button, FormField, NgayInput, NhomChon, QueryState, VungNhap } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { ApiError } from '@/lib/api';
import { fmtDate, money } from '@/lib/format';
import { keys } from '@/lib/query/keys';
import { useDebouncedValue } from '@/lib/hooks/useDebouncedValue';
import { useEnterChuyenO } from '@/lib/hooks/useEnterChuyenO';
import {
  useCustomerOptions,
  useFeeQuote,
  useMembershipEligibility,
  useMembershipPackage,
  useMembershipParticipants,
  useUpgradeOptions,
} from '@/features/hoi-vien/hooks/useMembershipQueries';
import {
  newMembershipCommandKey,
  useDecideMembershipChange,
  useDecideMembershipFreeze,
  useSubmitMembershipChange,
  useSubmitMembershipFreeze,
} from '@/features/hoi-vien/hooks/useMembershipMutations';
import { packageServicesApi } from './api';
import type { PackageOption, PackageServiceKind } from './types';

/* Transfer / upgrade / freeze of a package, started from Bán hàng › Đơn phí dịch vụ (15/12/2026) instead of the
   package's Requests tab. Same rules and endpoints as before; when the person creating it may approve it
   (the server says so on the new request), it is approved right away — otherwise it waits for a manager. */

const KINDS: PackageServiceKind[] = ['transfer', 'upgrade', 'freeze'];

/* 'YYYY-MM-DD' → 00:00 local (club time) + `addDays`; a freeze runs [first day 00:00, day after last 00:00). */
function dayIso(value: string, addDays = 0): string | undefined {
  if (!value) return undefined;
  const date = new Date(`${value}T00:00:00`);
  if (Number.isNaN(date.getTime())) return undefined;
  date.setDate(date.getDate() + addDays);
  return date.toISOString();
}

function today(): string {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

export function PackageServiceCreate({ initialKind, onDone }: { initialKind?: PackageServiceKind; onDone: () => void }) {
  const t = useT();
  const { current } = useLocationScope();
  const scope = { location: current };
  const [search, setSearch] = useState('');
  const debounced = useDebouncedValue(search.trim(), 300);
  const [picked, setPicked] = useState<PackageOption | null>(null);
  const found = useQuery({
    queryKey: keys.hoiVien.packageSearch(debounced, scope),
    queryFn: () => packageServicesApi.packages(debounced, current !== ALL_LOCATIONS ? current : undefined),
    enabled: !picked && debounced.length >= 2,
  });

  if (!picked) {
    return (
      <VungNhap className="space-y-3">
        <FormField label={t('packageServices.findPackage')} htmlFor="ps-search" hint={t('packageServices.findHint')}>
          <input
            id="ps-search"
            className="field"
            autoFocus
            value={search}
            onChange={(e) => setSearch(e.target.value)}
          />
        </FormField>
        {debounced.length >= 2 ? (
          <QueryState
            isLoading={found.isLoading}
            isError={found.isError}
            error={found.error}
            isEmpty={(found.data ?? []).length === 0}
            emptyText={t('packageServices.noPackage')}
            onRetry={() => void found.refetch()}
          >
            <ul className="divide-y divide-line rounded-control border border-line">
              {(found.data ?? []).map((p) => (
                <li key={p.id}>
                  {/* Multi-line clickable card (CHUAN_UI §3 exception). */}
                  <button
                    type="button"
                    className="w-full px-3 py-2 text-left hover:bg-brand-soft"
                    onClick={() => setPicked(p)}
                  >
                    <span className="block text-sm font-medium text-ink">
                      {p.membershipNo} · {p.productName}
                    </span>
                    <span className="block text-xs text-muted">
                      {p.customerName ?? '—'}
                      {p.customerPhone ? ` · ${p.customerPhone}` : ''} · {t(`contractImport.packageStatus.${p.status}`)}
                      {p.validUntil ? ` · ${t('contractImport.until')} ${fmtDate(p.validUntil)}` : ''}
                      {p.branchName ? ` · ${p.branchName}` : ''}
                    </span>
                  </button>
                </li>
              ))}
            </ul>
          </QueryState>
        ) : null}
      </VungNhap>
    );
  }

  return (
    <ServiceForm
      pkg={picked}
      initialKind={initialKind}
      scope={scope}
      onBack={() => setPicked(null)}
      onDone={onDone}
    />
  );
}

function ServiceForm({
  pkg,
  initialKind,
  scope,
  onBack,
  onDone,
}: {
  pkg: PackageOption;
  initialKind?: PackageServiceKind;
  scope: object;
  onBack: () => void;
  onDone: () => void;
}) {
  const t = useT();
  const formRef = useRef<HTMLFormElement>(null);
  useEnterChuyenO(formRef);
  const membership = useMembershipPackage(pkg.id, scope);
  const eligibility = useMembershipEligibility(pkg.id, scope, true);
  const participants = useMembershipParticipants(pkg.id, scope, true);
  const [kind, setKind] = useState<PackageServiceKind>(initialKind ?? 'transfer');
  const [key, setKey] = useState(() => newMembershipCommandKey('service'));
  const [reason, setReason] = useState('');
  // transfer
  const [oldParticipantId, setOldParticipantId] = useState('');
  const [newRecipient, setNewRecipient] = useState(false);
  const [newCustomerId, setNewCustomerId] = useState('');
  const [customerSearch, setCustomerSearch] = useState('');
  const [newName, setNewName] = useState('');
  const [newPhone, setNewPhone] = useState('');
  const [newDob, setNewDob] = useState('');
  const [fee, setFee] = useState('');
  const [feeReason, setFeeReason] = useState('');
  // upgrade
  const [targetVersionId, setTargetVersionId] = useState('');
  // freeze
  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');

  const changed = () => setKey(newMembershipCommandKey('service'));
  const customers = useCustomerOptions(customerSearch, scope, kind === 'transfer' && !newRecipient);
  const upgrade = useUpgradeOptions(pkg.id, scope, kind === 'upgrade');
  const target = upgrade.data?.goi.find((g) => g.versionId === targetVersionId);
  const feeNumber = Number(fee || '0');
  const quote = useFeeQuote(
    { membershipId: pkg.id, type: 'transfer', amount: feeNumber > 0 ? fee : undefined },
    scope,
    kind === 'transfer',
  );
  const free = kind === 'transfer' && quote.data?.free === true;
  const blockedFee = Boolean(quote.data?.lyDoKhongDuoc) || quote.data?.thieuSanPhamPhi === true;

  const submitChange = useSubmitMembershipChange();
  const decideChange = useDecideMembershipChange();
  const submitFreeze = useSubmitMembershipFreeze();
  const decideFreeze = useDecideMembershipFreeze();
  const pending = submitChange.isPending || decideChange.isPending || submitFreeze.isPending || decideFreeze.isPending;
  const err = submitChange.error ?? submitFreeze.error;
  const fields = err instanceof ApiError ? err.fieldErrors : {};

  const allowed = eligibility.data?.allowedActions[
    kind === 'transfer' ? 'requestTransfer' : kind === 'upgrade' ? 'requestUpgrade' : 'freeze'
  ];
  const ready =
    reason.trim() !== '' &&
    membership.data?.updatedAt !== undefined &&
    allowed?.allowed === true &&
    (kind === 'transfer'
      ? oldParticipantId !== '' &&
        (newRecipient ? newName.trim() !== '' : newCustomerId !== '') &&
        (free || feeNumber === 0 || (feeReason.trim() !== '' && !blockedFee))
      : kind === 'upgrade'
        ? target !== undefined
        : from !== '' && to !== '' && to >= from);

  function submit() {
    if (!ready || !membership.data?.updatedAt) return;
    if (kind === 'freeze') {
      const f = dayIso(from);
      const e = dayIso(to, 1);
      if (!f || !e) return;
      submitFreeze.mutate(
        { id: pkg.id, command: { freezeFrom: f, freezeTo: e, reason: reason.trim(), idempotencyKey: key } },
        {
          onSuccess: (res) => {
            /* The creator may approve: approve now (the server checks again). */
            if (res.duyetDuoc) decideFreeze.mutate({ freezeId: res.id, action: 'approve' }, { onSettled: onDone });
            else onDone();
          },
        },
      );
      return;
    }
    submitChange.mutate(
      {
        requestType: kind,
        membershipId: pkg.id,
        reason: reason.trim(),
        expectedVersion: membership.data.updatedAt,
        idempotencyKey: key,
        oldParticipantId: kind === 'transfer' ? oldParticipantId : undefined,
        newCustomerId: kind === 'transfer' && !newRecipient ? newCustomerId : undefined,
        newRecipient:
          kind === 'transfer' && newRecipient
            ? { fullName: newName.trim(), phone: newPhone.trim() || undefined, dateOfBirth: newDob || undefined }
            : undefined,
        targetProductVersionId: kind === 'upgrade' ? targetVersionId : undefined,
        transferFeeAmount: kind === 'transfer' && !free && fee !== '' ? fee : undefined,
        transferFeeReason: kind === 'transfer' && !free && feeReason.trim() !== '' ? feeReason.trim() : undefined,
      },
      {
        onSuccess: (res) => {
          if (res.allowedActions.approve?.allowed) {
            decideChange.mutate(
              { id: res.id, action: 'approve', command: { expectedVersion: res.updatedAt } },
              { onSettled: onDone },
            );
          } else onDone();
        },
      },
    );
  }

  return (
    <VungNhap>
      <form
        ref={formRef}
        className="space-y-4"
        onSubmit={(e) => {
          e.preventDefault();
          submit();
        }}
      >
        <div className="flex items-start justify-between gap-2 rounded-control border border-line p-3">
          <div className="text-sm">
            <p className="font-medium text-ink">
              {pkg.membershipNo} · {pkg.productName}
            </p>
            <p className="text-xs text-muted">
              {pkg.customerName ?? '—'}
              {pkg.validUntil ? ` · ${t('contractImport.until')} ${fmtDate(pkg.validUntil)}` : ''}
            </p>
          </div>
          <Button size="sm" variant="link" onClick={onBack}>
            {t('packageServices.otherPackage')}
          </Button>
        </div>

        <NhomChon
          aria-label={t('packageServices.kind')}
          value={kind}
          onChange={(v) => {
            setKind(v);
            changed();
          }}
          options={KINDS.map((k) => ({ value: k, label: t(`packageServices.kind.${k}`) }))}
        />
        {allowed && !allowed.allowed ? (
          <p className="text-sm text-warn">
            {allowed.reason === 'NOT_FROZEN' ? t('dcGoi.lyDo.NOT_FROZEN') : t(`membership.reason.${allowed.reason ?? 'NOT_ELIGIBLE'}`)}
          </p>
        ) : null}

        {kind === 'transfer' ? (
          <>
            <FormField label={t('membership.change.oldParticipant')} htmlFor="ps-old" error={fields.oldParticipantId} required>
              <select
                id="ps-old"
                className="field"
                value={oldParticipantId}
                onChange={(e) => {
                  setOldParticipantId(e.target.value);
                  changed();
                }}
              >
                <option value="">{t('membership.change.chooseParticipant')}</option>
                {(participants.data ?? []).map((p) => (
                  <option key={p.id} value={p.id}>
                    {p.customerName}
                  </option>
                ))}
              </select>
            </FormField>
            <label className="flex items-center gap-2 text-sm">
              <input
                type="checkbox"
                checked={newRecipient}
                onChange={(e) => {
                  setNewRecipient(e.target.checked);
                  changed();
                }}
              />
              {t('membership.change.nguoiNhanMoi')}
            </label>
            {newRecipient ? (
              <div className="grid gap-3 sm:grid-cols-3">
                <FormField label={t('chung.hoTen')} htmlFor="ps-new-name" error={fields['newRecipient.fullName']} required>
                  <input id="ps-new-name" className="field" value={newName} onChange={(e) => { setNewName(e.target.value); changed(); }} />
                </FormField>
                <FormField label={t('chung.dienThoai')} htmlFor="ps-new-phone" error={fields['newRecipient.phone']}>
                  <input id="ps-new-phone" className="field" inputMode="tel" value={newPhone} onChange={(e) => { setNewPhone(e.target.value); changed(); }} />
                </FormField>
                <FormField label={t('chung.ngaySinh')} htmlFor="ps-new-dob">
                  <NgayInput className="field" id="ps-new-dob" value={newDob} onChange={(e) => { setNewDob(e.target.value); changed(); }} />
                </FormField>
              </div>
            ) : (
              <>
                <FormField label={t('membership.change.findCustomer')} htmlFor="ps-cus-search">
                  <input id="ps-cus-search" className="field" value={customerSearch} onChange={(e) => setCustomerSearch(e.target.value)} />
                </FormField>
                <FormField label={t('membership.change.newCustomer')} htmlFor="ps-new-customer" error={fields.newCustomerId} required>
                  <select
                    id="ps-new-customer"
                    className="field"
                    value={newCustomerId}
                    onChange={(e) => {
                      setNewCustomerId(e.target.value);
                      changed();
                    }}
                  >
                    <option value="">{t('membership.change.chooseCustomer')}</option>
                    {(customers.data ?? []).map((c) => (
                      <option key={c.id} value={c.id}>
                        {c.customerCode} · {c.fullName}
                      </option>
                    ))}
                  </select>
                </FormField>
              </>
            )}
            {free ? (
              <p className="text-sm font-semibold text-ok">{t('membership.xemPhi.mienPhi')}</p>
            ) : (
              <div className="grid gap-3 sm:grid-cols-2">
                <FormField label={t('membership.change.transferFeeAmount')} htmlFor="ps-fee" error={fields.transferFeeAmount} hint={t('membership.change.transferFeeHint')}>
                  <input id="ps-fee" type="number" min="0" step="1000" className="field" value={fee} onChange={(e) => { setFee(e.target.value); changed(); }} />
                </FormField>
                {feeNumber > 0 ? (
                  <FormField label={t('membership.change.transferFeeReason')} htmlFor="ps-fee-reason" error={fields.transferFeeReason} required>
                    <input id="ps-fee-reason" className="field" value={feeReason} onChange={(e) => { setFeeReason(e.target.value); changed(); }} />
                  </FormField>
                ) : null}
              </div>
            )}
            {quote.data?.lyDoKhongDuoc ? <p className="text-sm text-warn">{quote.data.lyDoKhongDuoc}</p> : null}
            {quote.data?.phi != null ? (
              <p className="text-sm font-semibold text-ink">
                {t('membership.xemPhi.tong')}: {money(quote.data.phi)}
              </p>
            ) : null}
            {quote.data?.thieuSanPhamPhi ? <p className="text-sm text-warn">{t('membership.xemPhi.thieuSanPham')}</p> : null}
          </>
        ) : null}

        {kind === 'upgrade' ? (
          <QueryState isLoading={upgrade.isLoading} isError={upgrade.isError} error={upgrade.error} onRetry={() => void upgrade.refetch()}>
            {upgrade.data?.lyDoKhongDuoc ? (
              <p className="text-sm text-warn">{upgrade.data.lyDoKhongDuoc}</p>
            ) : (
              <>
                <p className="text-sm text-muted">
                  {t('membership.management.remainingValue')}: {money(upgrade.data?.giaTriConLai ?? 0)}
                  {upgrade.data?.buoiConLai != null ? ` (${upgrade.data.buoiConLai} ${t('membership.nangCap.buoi')})` : ''}
                </p>
                <FormField label={t('membership.nangCap.goiDich')} htmlFor="ps-target" error={fields.targetProductVersionId} hint={t('membership.nangCap.luat')} required>
                  <select
                    id="ps-target"
                    className="field"
                    value={targetVersionId}
                    onChange={(e) => {
                      setTargetVersionId(e.target.value);
                      changed();
                    }}
                  >
                    <option value="">
                      {upgrade.data?.goi.length === 0 ? t('membership.nangCap.khongCoGoi') : t('membership.nangCap.chonGoi')}
                    </option>
                    {(upgrade.data?.goi ?? []).map((g) => (
                      <option key={g.versionId} value={g.versionId}>
                        {g.ten} · {money(g.gia)}
                      </option>
                    ))}
                  </select>
                </FormField>
                {target ? (
                  <p className="text-sm font-semibold text-ink">
                    {t('membership.management.priceDifference')}: {money(target.tienBu)}
                  </p>
                ) : null}
                <p className="text-xs text-muted">{t('packageServices.upgradeFeeHint')}</p>
              </>
            )}
          </QueryState>
        ) : null}

        {kind === 'freeze' ? (
          <div className="grid gap-3 sm:grid-cols-2">
            <FormField label={t('chung.tuNgay')} htmlFor="ps-from" error={fields.freezeFrom} required>
              <NgayInput className="field" id="ps-from" min={today()} value={from} onChange={(e) => { setFrom(e.target.value); changed(); }} />
            </FormField>
            <FormField label={t('dcGoi.baoLuu.denHetNgay')} htmlFor="ps-to" error={fields.freezeTo} hint={t('dcGoi.baoLuu.luat')} required>
              <NgayInput className="field" id="ps-to" min={from || today()} value={to} onChange={(e) => { setTo(e.target.value); changed(); }} />
            </FormField>
            <p className="text-xs text-muted sm:col-span-2">{t('packageServices.freezeFeeHint')}</p>
          </div>
        ) : null}

        <FormField label={t('membership.field.reason')} htmlFor="ps-reason" error={fields.reason} required>
          <textarea id="ps-reason" className="field min-h-20" value={reason} onChange={(e) => { setReason(e.target.value); changed(); }} />
        </FormField>
        <p className="text-xs text-muted">{t('packageServices.approveHint')}</p>
        <div className="flex justify-end gap-2">
          <Button type="button" variant="ghost" onClick={onDone}>
            {t('action.huy')}
          </Button>
          <Button type="submit" data-nut-luu disabled={!ready || pending}>
            <Send className="h-4 w-4" aria-hidden />
            {t('action.gui')}
          </Button>
        </div>
      </form>
    </VungNhap>
  );
}
