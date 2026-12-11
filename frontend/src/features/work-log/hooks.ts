import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { useMotLuot } from '@/lib/query/motLuot';
import { invalidateAffected, keys } from '@/lib/query/keys';
import { workLogApi } from './api';
import type { TaskInput, WorkLogInput } from './types';

export function useWorkLog(date: string) {
  return useQuery({ queryKey: keys.workLog.day(date), queryFn: () => workLogApi.log(date) });
}

export function useTeamWorkLog(branchId: string | undefined, date: string) {
  return useQuery({
    queryKey: keys.workLog.team(branchId ?? '', date),
    queryFn: () => workLogApi.team(branchId!, date),
    enabled: Boolean(branchId),
  });
}

export function useDailyPlan() {
  return useQuery({ queryKey: keys.workLog.plan, queryFn: () => workLogApi.plan() });
}

/** Write commands: call the API, refresh the work log queries, toast. Field errors stay on mutation.error. */
function useCommand<V, R>(call: (vars: V) => Promise<R>, okKey: string | ((result: R) => string) | null) {
  const qc = useQueryClient();
  const t = useT();
  const reportError = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: call,
      onSuccess: async (result: R) => {
        await invalidateAffected(qc, 'workLogChanged');
        if (okKey) toast.ok(t(typeof okKey === 'function' ? okKey(result) : okKey));
      },
      onError: reportError,
    }),
  );
}

export function useSaveWorkLog() {
  return useCommand((input: WorkLogInput) => workLogApi.save(input), 'workLog.saved');
}

export function useSubmitWorkLog() {
  return useCommand((date: string) => workLogApi.submit(date), 'workLog.submittedToast');
}

export function useAddTask() {
  return useCommand((input: TaskInput) => workLogApi.addTask(input), null);
}

export function useSetTaskDone() {
  return useCommand((v: { id: string; done: boolean }) => workLogApi.setDone(v.id, v.done), null);
}

export function useRemind() {
  return useCommand(
    (v: { branchId: string; employeeId: string; date: string }) => workLogApi.remind(v.branchId, v.employeeId, v.date),
    (r) => (r.pushQueued ? 'workLog.team.remindedPush' : 'workLog.team.remindedInApp'),
  );
}
