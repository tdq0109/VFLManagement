import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useT } from '@/components/shell/NgonNguProvider';
import { toast } from '@/components/ui';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { useMotLuot } from '@/lib/query/motLuot';
import { keys } from '@/lib/query/keys';
import { hoiVienApi } from '../api';
import type {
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
}) {
  const qc = useQueryClient();
  const t = useT();
  const onError = useBaoLoiGhi();

  return useMotLuot(
    useMutation({
      mutationFn: options.mutationFn,
      onSuccess: async () => {
        await qc.invalidateQueries({ queryKey: keys.hoiVien.all });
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

export function useSubmitMembershipChange() {
  return useMembershipMutation({
    mutationFn: (command: ChangeRequestSubmitCommand) => hoiVienApi.submitChange(command),
    successKey: 'membership.toast.changeSubmitted',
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
  });
}

export function useApplyMembershipChange() {
  return useMembershipMutation({
    mutationFn: (id: string) => hoiVienApi.applyChange(id),
    successKey: 'membership.toast.changeApplied',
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
