import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { useMotLuot } from '@/lib/query/motLuot';
import { invalidateAffected, keys } from '@/lib/query/keys';
import { checkInApi } from './api';
import type { LocLuot } from './types';

/** Hồ sơ vào cửa của khách đang chọn tại CLB. Luôn đọc mới: gói / lịch đổi theo phút. */
export function useHoSoVaoCua(khachId: string | null, locationId: string | undefined) {
  return useQuery({
    queryKey: keys.checkIn.hoSo(khachId ?? '', locationId ?? ''),
    queryFn: () => checkInApi.hoSo(khachId as string, locationId as string),
    enabled: khachId !== null && locationId !== undefined,
    staleTime: 0,
  });
}

/** Lượt vào / bị từ chối hôm nay tại CLB. */
export function useLuotHomNay(locationId: string | undefined, chi: LocLuot, trang = 1, soDong = 20) {
  return useQuery({
    queryKey: keys.checkIn.luot(locationId ?? '', chi, trang, soDong),
    queryFn: () => checkInApi.luot(locationId as string, chi, trang, soDong),
    placeholderData: (truoc) => truoc,
    enabled: locationId !== undefined,
    refetchInterval: 60_000,
  });
}

/** CHK-01: tìm khách. Là mutation chứ không phải query — mỗi lần quét là một lần đứng ở cửa. */
export function useTimKhach() {
  const baoLoi = useBaoLoiGhi();
  return useMutation({
    mutationFn: (vars: { q: string; locationId: string; quet: boolean }) =>
      checkInApi.tim(vars.q, vars.locationId, vars.quet),
    onError: baoLoi,
  });
}

/** CHK-05 / CHK-06: vào cửa — đạt thì ghi lượt vào, không đạt thì ghi lượt bị từ chối. */
export function useVaoCua() {
  const qc = useQueryClient();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: checkInApi.vaoCua,
      onSuccess: () => invalidateAffected(qc, 'vaoCua'),
      onError: baoLoi,
    }),
  );
}

/** CHK-07: Quản lý CLB cho vào ngoại lệ. */
export function useNgoaiLe() {
  const qc = useQueryClient();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: checkInApi.ngoaiLe,
      onSuccess: () => invalidateAffected(qc, 'vaoCua'),
      onError: baoLoi,
    }),
  );
}
