import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import type { BoLocLop } from './types';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { invalidateAffected, keys } from '@/lib/query/keys';
import { lopNhomApi } from './api';

/* Đọc / ghi Lớp nhóm. Mọi lệnh ghi làm mới nhánh lop-nhom và báo cáo ngày (số lớp trong ngày). */

export function useDanhMucLop() {
  return useQuery({ queryKey: keys.lopNhom.danhMuc, queryFn: lopNhomApi.danhMuc });
}

/** `tatCa` = cả studio đã ngừng (tab Studio); ô chọn studio ở lớp / buổi chỉ lấy studio đang dùng. */
export function useStudio(locationId: string | undefined, tatCa = false) {
  return useQuery({
    queryKey: [...keys.lopNhom.studio(locationId ?? ''), tatCa] as const,
    queryFn: () => lopNhomApi.studio(locationId as string, tatCa),
    enabled: Boolean(locationId),
  });
}

export function useHlvLop(locationId: string | undefined) {
  return useQuery({
    queryKey: keys.lopNhom.hlv(locationId ?? ''),
    queryFn: () => lopNhomApi.hlv(locationId as string),
    enabled: Boolean(locationId),
  });
}

export function useDanhSachLop(loc: BoLocLop) {
  return useQuery({ queryKey: keys.lopNhom.lop(loc), queryFn: () => lopNhomApi.lop(loc) });
}

export function useBuoiLop(loc: { locationId?: string; tuNgay: string; denNgay: string; lopId?: string }, enabled = true) {
  return useQuery({ queryKey: keys.lopNhom.buoi(loc), queryFn: () => lopNhomApi.buoi(loc), enabled });
}

export function useDangKyLop(lopId: string | null) {
  return useQuery({
    queryKey: keys.lopNhom.dangKy(lopId ?? ''),
    queryFn: () => lopNhomApi.dangKy(lopId as string),
    enabled: Boolean(lopId),
  });
}

export function useHoiVienChon(locationId: string | undefined, q: string, enabled: boolean) {
  return useQuery({
    queryKey: keys.lopNhom.hoiVien({ locationId, q }),
    queryFn: () => lopNhomApi.hoiVien(locationId as string, q),
    enabled: enabled && Boolean(locationId),
  });
}

/** Một hook cho mọi lệnh ghi của màn — mỗi lệnh là một hàm gọi API. */
export function useLenhLop<TVars, TData>(fn: (v: TVars) => Promise<TData>) {
  const qc = useQueryClient();
  const baoLoi = useBaoLoiGhi();
  return useMutation({
    mutationFn: fn,
    onSuccess: () => invalidateAffected(qc, 'lopNhomThayDoi'),
    onError: baoLoi,
  });
}

export function useDangKyBuoi(buoiId: string) {
  return useQuery({ queryKey: keys.lopNhom.dangKyBuoi(buoiId), queryFn: () => lopNhomApi.dangKyBuoi(buoiId) });
}
