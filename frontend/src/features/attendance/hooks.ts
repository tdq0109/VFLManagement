import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { invalidateAffected, keys } from '@/lib/query/keys';
import { attendanceApi } from './api';
import type { DeskPunchInput } from './types';

/** Shift monitor of one club on one day; refreshed every minute while the screen is open. */
export function useMonitor(locationId: string | undefined, date: string) {
  return useQuery({
    queryKey: keys.attendance.monitor(locationId ?? '', date),
    queryFn: () => attendanceApi.monitor(locationId as string, date),
    enabled: !!locationId,
    refetchInterval: 60_000,
  });
}

export function usePunches(locationId: string | undefined, employeeId: string | undefined, date: string) {
  return useQuery({
    queryKey: keys.attendance.punches(locationId ?? '', employeeId ?? '', date),
    queryFn: () => attendanceApi.punches(locationId as string, employeeId as string, date),
    enabled: !!locationId && !!employeeId,
  });
}

export function useDeskPunch() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (input: DeskPunchInput) => attendanceApi.punchAtDesk(input),
    onSuccess: () => invalidateAffected(qc, 'attendancePunched'),
  });
}
