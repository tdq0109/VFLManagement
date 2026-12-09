import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useT } from '@/components/shell/NgonNguProvider';
import { toast } from '@/components/ui';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { useMotLuot } from '@/lib/query/motLuot';
import { keys } from '@/lib/query/keys';
import { hoiVienApi } from '../api';
import type {
  BulkExtensionInput,
  CaiDatGoi,
  ChangeDecisionCommand,
  ChangeRequestSubmitCommand,
  FreezeSubmitCommand,
  MembershipGrantCommand,
  StaffAssignmentCommand,
  UsageAdjustmentCommand,
} from '../types';

export function newMembershipCommandKey(prefix: string): string {
  const suffix = globalThis.crypto?.randomUUID?.() ?? `${Date.now()}-${Math.random()}`;
  return `${prefix}:${suffix}`;
}

function useMembershipMutation<TData, TVariables>(options: {
  mutationFn: (variables: TVariables) => Promise<TData>;
  successKey: string;
  invalidateAddenda?: boolean;
}) {
  const qc = useQueryClient();
  const t = useT();
  const onError = useBaoLoiGhi();

  return useMotLuot(
    useMutation({
      mutationFn: options.mutationFn,
      onSuccess: async () => {
        await qc.invalidateQueries({ queryKey: keys.hoiVien.all });
        /* Duyệt / từ chối đóng việc chờ duyệt ngay ở backend — chuông giảm luôn. */
        await qc.invalidateQueries({ queryKey: keys.thongBao.all });
        if (options.invalidateAddenda) {
          await qc.invalidateQueries({ queryKey: ['phu-luc'] });
        }
        toast.ok(t(options.successKey));
      },
      onError,
    }),
  );
}

export function useGrantMembership() {
  return useMembershipMutation({
    mutationFn: (command: MembershipGrantCommand) => hoiVienApi.grant(command),
    successKey: 'membership.toast.granted',
  });
}

export function useActivateMembership() {
  return useMembershipMutation({
    mutationFn: (variables: { id: string; expectedVersion?: string; idempotencyKey: string }) =>
      hoiVienApi.activate(variables.id, {
        expectedVersion: variables.expectedVersion,
        idempotencyKey: variables.idempotencyKey,
      }),
    successKey: 'membership.toast.activated',
  });
}

/**
 * Thử kích hoạt lại một gói đã mắc.
 *
 * Không dùng `useMembershipMutation`: cái đó báo thành công cho mọi lời gọi không ném lỗi, còn
 * ở đây một lượt thử KHÔNG ném lỗi vẫn có thể là "vẫn chưa kích hoạt được". Backend trả 200
 * kèm `activationBlockCode` mới, và thông báo phải đọc từ đó — nếu không, người bấm sẽ tin là
 * gói đã sống trong khi nó vẫn đứng nguyên.
 */
export function useRetryMembershipActivation() {
  const qc = useQueryClient();
  const t = useT();
  const onError = useBaoLoiGhi();

  return useMotLuot(
    useMutation({
      mutationFn: (variables: { id: string }) => hoiVienApi.retryActivation(variables.id),
      onSuccess: async (goi) => {
        await qc.invalidateQueries({ queryKey: keys.hoiVien.all });
        if (goi.status === 'active') {
          toast.ok(t('membership.toast.activated'));
        } else {
          toast(
            t('membership.toast.retryStillBlocked', {
              lyDo: goi.activationBlockDetail ?? goi.activationBlockCode ?? '',
            }),
            'bad',
            10000,
          );
        }
      },
      onError,
    }),
  );
}

export function useAdjustMembershipUsage() {
  return useMembershipMutation({
    mutationFn: (variables: { id: string; command: UsageAdjustmentCommand }) =>
      hoiVienApi.adjustUsage(variables.id, variables.command),
    successKey: 'membership.toast.adjusted',
  });
}

export function useSubmitMembershipFreeze() {
  return useMembershipMutation({
    mutationFn: (variables: { id: string; command: FreezeSubmitCommand }) =>
      hoiVienApi.submitFreeze(variables.id, variables.command),
    successKey: 'membership.toast.freezeSubmitted',
  });
}

export function useCancelMembershipFreeze() {
  return useMembershipMutation({
    mutationFn: (variables: { freezeId: string; reason?: string }) =>
      hoiVienApi.cancelFreeze(variables.freezeId, variables.reason),
    successKey: 'membership.toast.freezeCancelled',
  });
}

/** Đợt C: duyệt / từ chối bảo lưu và mở lại sớm (MEM-05/06). */
export function useDecideMembershipFreeze() {
  return useMembershipMutation({
    mutationFn: (variables: { freezeId: string; action: 'approve' | 'reject' | 'resume'; reason?: string }) =>
      hoiVienApi.decideFreeze(variables.freezeId, variables.action, variables.reason),
    successKey: 'dcGoi.toast.baoLuuCapNhat',
  });
}

export function useSubmitMembershipChange() {
  return useMembershipMutation({
    mutationFn: (command: ChangeRequestSubmitCommand) => hoiVienApi.submitChange(command),
    successKey: 'membership.toast.changeSubmitted',
  });
}

export function useSavePackageSettings() {
  return useMembershipMutation({
    mutationFn: (input: CaiDatGoi) => hoiVienApi.savePackageSettings(input),
    successKey: 'membership.caiDat.daLuu',
  });
}

export function useRunBulkExtension() {
  return useMembershipMutation({
    mutationFn: (input: BulkExtensionInput) => hoiVienApi.runBulkExtension(input),
    successKey: 'membership.giaHanLoat.daChay',
  });
}

export function useRevertBulkExtension() {
  return useMembershipMutation({
    mutationFn: (variables: { id: string; reason: string }) => hoiVienApi.revertBulkExtension(variables.id, variables.reason),
    successKey: 'membership.giaHanLoat.daHuy',
  });
}

export function useDecideMembershipChange() {
  return useMembershipMutation({
    mutationFn: (variables: {
      id: string;
      action: 'approve' | 'reject' | 'cancel';
      command: ChangeDecisionCommand;
    }) => hoiVienApi.decideChange(variables.id, variables.action, variables.command),
    successKey: 'membership.toast.changeDecided',
    invalidateAddenda: true,
  });
}

export function useApplyMembershipChange() {
  return useMembershipMutation({
    mutationFn: (id: string) => hoiVienApi.applyChange(id),
    successKey: 'membership.toast.changeApplied',
    invalidateAddenda: true,
  });
}

export function useAssignMembershipStaff() {
  return useMembershipMutation({
    mutationFn: (variables: { id: string; command: StaffAssignmentCommand }) =>
      hoiVienApi.assign(variables.id, variables.command),
    successKey: 'membership.toast.assigned',
  });
}

export function useRenewMembership() {
  return useMembershipMutation({
    mutationFn: (variables: { id: string; productVersionId: string; quantity?: number }) =>
      hoiVienApi.renew(variables.id, variables.productVersionId, variables.quantity),
    successKey: 'membership.toast.renewalStarted',
  });
}
