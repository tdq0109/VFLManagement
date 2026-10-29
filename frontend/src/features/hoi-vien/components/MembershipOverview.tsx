'use client';

import { useId, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Play, RotateCw, TriangleAlert } from 'lucide-react';
import { Button, ConfirmDialog, QueryState } from '@/components/ui';
import { useSession } from '@/components/auth/SessionProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { sanPhamApi } from '@/features/san-pham/api';
import { hasMinRole } from '@/lib/auth/permissions';
import { fmtDateTime } from '@/lib/format';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { keys } from '@/lib/query/keys';
import {
  useActivateMembership,
  useRetryMembershipActivation,
  newMembershipCommandKey,
} from '../hooks/useMembershipMutations';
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
  const thuLai = useRetryMembershipActivation();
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

      {membership.activationBlockCode ? (
        /* Vì sao gói này chưa sống — đọc từ chính bản ghi, không tính lại tại chỗ.
        
           Danh sách điều kiện phía dưới nói tình trạng HIỆN TẠI; khối này nói lần thử GẦN
           NHẤT đã vướng gì và vào lúc nào. Hai câu hỏi khác nhau: sau khi ai đó khai
           `plan_benefits`, điều kiện bên dưới đã xanh trong khi gói vẫn `pending` vì chưa ai
           thử lại — và chỉ khối này nói ra điều đó. */
        <div className="flex items-start gap-3 rounded-md border border-bad/30 bg-bad/5 p-3">
          <TriangleAlert className="mt-0.5 h-4 w-4 shrink-0 text-bad" aria-hidden />
          <div className="min-w-0 flex-1 space-y-1">
            <p className="text-sm font-semibold text-ink">
              {t('membership.blocked.title')}
            </p>
            <p className="text-sm text-ink">{membership.activationBlockDetail}</p>
            <p className="text-xs text-muted">
              {t('membership.blocked.lastAttempt', {
                luc: fmtDateTime(membership.lastActivationAttemptAt),
                ma: membership.activationBlockCode,
              })}
            </p>
            {membership.activationBlockCode === 'DURATION_DEFINED' ? (
              <BoSungThoiHan
                goiId={membership.id}
                dangThuLai={thuLai.isPending}
                onXong={() => thuLai.mutate({ id: membership.id })}
              />
            ) : null}
          </div>
          <Button
            size="sm"
            variant="ghost"
            disabled={thuLai.isPending}
            onClick={() => thuLai.mutate({ id: membership.id })}
          >
            <RotateCw className="h-4 w-4" />
            {t('membership.action.retryActivation')}
          </Button>
        </div>
      ) : null}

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

/**
 * Cách sửa ngay tại chỗ cho vướng DURATION_DEFINED (phản hồi 29/10: thẻ báo lỗi mà không có bước sửa):
 * điền hạn dùng (tháng) cho phiên bản giá chưa khai thời hạn mà gói đã mua, rồi thử kích hoạt lại luôn.
 * Áp dụng cho mọi gói đang chờ của cùng phiên bản. Chỉ người sửa được sản phẩm thấy ô nhập (backend kiểm
 * lại: Quản lý trở lên hoặc PRODUCT_MANAGE); người khác thấy lời nhắn nhờ người có quyền.
 */
function BoSungThoiHan({ goiId, dangThuLai, onXong }: { goiId: string; dangThuLai: boolean; onXong: () => void }) {
  const t = useT();
  const uid = useId();
  const user = useSession();
  const qc = useQueryClient();
  const onError = useBaoLoiGhi();
  const [soThang, setSoThang] = useState('');
  const duocSua =
    hasMinRole(user, 'manager')
    || (user.permissions ?? []).includes('PRODUCT_MANAGE')
    || Object.values(user.branchPermissions ?? {}).some((ds) => ds.includes('PRODUCT_MANAGE'));
  const luu = useMutation({
    mutationFn: (thang: number) => sanPhamApi.boSungThoiHan(goiId, thang),
    onSuccess: async () => {
      await qc.invalidateQueries({ queryKey: keys.sanPham.all });
      onXong();
    },
    onError,
  });
  const so = Number(soThang);
  const hopLe = Number.isInteger(so) && so >= 1 && so <= 120;

  if (!duocSua) {
    return <p className="pt-1 text-xs text-ink">{t('membership.boSungThoiHan.nhoNguoiCoQuyen')}</p>;
  }
  return (
    <div className="mt-2 space-y-1.5 rounded-control border border-line bg-surface p-2">
      <p className="text-xs text-ink">{t('membership.boSungThoiHan.moTa')}</p>
      <div className="flex flex-wrap items-end gap-2">
        <label className="space-y-1 text-xs" htmlFor={`${uid}-thang`}>
          <span className="font-medium text-ink">{t('sanPham.hanDungThang')}</span>
          <input
            id={`${uid}-thang`}
            type="number"
            min={1}
            max={120}
            inputMode="numeric"
            className="field w-28"
            value={soThang}
            onChange={(e) => setSoThang(e.target.value)}
          />
        </label>
        <Button
          size="sm"
          disabled={!hopLe || luu.isPending || dangThuLai}
          onClick={() => luu.mutate(so)}
        >
          {luu.isPending || dangThuLai ? t('state.dangLuu') : t('membership.boSungThoiHan.nut')}
        </Button>
      </div>
    </div>
  );
}
