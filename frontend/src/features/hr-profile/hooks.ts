import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { invalidateAffected, keys } from '@/lib/query/keys';
import { hrProfileApi } from './api';
import type { NewPayTerm, NewPosition, PositionChange } from './types';

export function usePositions(employeeId: string) {
  return useQuery({
    queryKey: keys.nhanVien.positions(employeeId),
    queryFn: () => hrProfileApi.positions(employeeId),
  });
}

export function useManagerCandidates(employeeId: string, enabled: boolean) {
  return useQuery({
    queryKey: keys.nhanVien.managerCandidates(employeeId),
    queryFn: () => hrProfileApi.managerCandidates(employeeId),
    enabled,
    staleTime: 60_000,
  });
}

/** Positions change club access, the profile header and payroll lists: refresh the whole employee branch. */
export function usePositionMutations(employeeId: string) {
  const qc = useQueryClient();
  const done = () => invalidateAffected(qc, 'nhanVienThayDoi');
  return {
    add: useMutation({
      mutationFn: (input: NewPosition) => hrProfileApi.addPosition(employeeId, input),
      onSuccess: done,
    }),
    change: useMutation({
      mutationFn: ({ positionId, input }: { positionId: string; input: PositionChange }) =>
        hrProfileApi.changePosition(employeeId, positionId, input),
      onSuccess: done,
    }),
    end: useMutation({
      mutationFn: ({ positionId, validTo }: { positionId: string; validTo?: string }) =>
        hrProfileApi.endPosition(employeeId, positionId, validTo),
      onSuccess: done,
    }),
  };
}

export function usePayTerms(employeeId: string) {
  return useQuery({
    queryKey: keys.nhanVien.payTerms(employeeId),
    queryFn: () => hrProfileApi.payTerms(employeeId),
  });
}

export function useAddPayTerm(employeeId: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (input: NewPayTerm) => hrProfileApi.addPayTerm(employeeId, input),
    onSuccess: () => invalidateAffected(qc, 'nhanVienThayDoi'),
  });
}
