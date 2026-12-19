import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { keys } from '@/lib/query/keys';
import { contractStartApi } from './api';

/** Start dates waiting for a director, one page. */
export function usePendingStartApprovals(page: number, pageSize: number, enabled = true) {
  return useQuery({
    queryKey: keys.contractStart.pending(page, pageSize),
    queryFn: () => contractStartApi.pending(page, pageSize),
    placeholderData: keepPreviousData,
    enabled,
  });
}

type Decision = { kind: 'approve'; orderItemId: string; note?: string } | { kind: 'reject'; orderItemId: string; note: string };

/** Approve / reject a far start date. Both re-run the activation, so contracts and members change too. */
export function useStartDecision() {
  const qc = useQueryClient();
  const t = useT();
  const onError = useBaoLoiGhi();
  return useMutation({
    mutationFn: (d: Decision) =>
      d.kind === 'approve' ? contractStartApi.approve(d.orderItemId, d.note) : contractStartApi.reject(d.orderItemId, d.note),
    onSuccess: async (res, d) => {
      await Promise.all([
        qc.invalidateQueries({ queryKey: keys.contractStart.all }),
        qc.invalidateQueries({ queryKey: keys.hopDong.all }),
        qc.invalidateQueries({ queryKey: keys.hoiVien.all }),
      ]);
      toast.ok(t(d.kind === 'approve' ? 'contractStart.toast.approved' : 'contractStart.toast.rejected'));
      if (res.stillWaiting) toast.info(res.stillWaiting, 10_000);
    },
    onError,
  });
}

/** Start a waiting package today (member came in). */
export function useActivateEarly() {
  const qc = useQueryClient();
  const t = useT();
  const onError = useBaoLoiGhi();
  return useMutation({
    mutationFn: (membershipId: string) => contractStartApi.activateEarly(membershipId),
    onSuccess: async () => {
      await Promise.all([
        qc.invalidateQueries({ queryKey: keys.contractStart.all }),
        qc.invalidateQueries({ queryKey: keys.hopDong.all }),
        qc.invalidateQueries({ queryKey: keys.hoiVien.all }),
        qc.invalidateQueries({ queryKey: keys.checkIn.all }),
      ]);
      toast.ok(t('contractStart.toast.activated'));
    },
    onError,
  });
}
