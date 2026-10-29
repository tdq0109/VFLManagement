import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { useMotLuot } from '@/lib/query/motLuot';
import { invalidateAffected, keys } from '@/lib/query/keys';
import { phieuThuApi } from './api';
import type { BoLocPhieu, LapPhieuInput, SuaPhieuInput } from './types';

/* Đọc / ghi Phiếu thu + Đối soát tháng. Mọi lệnh ghi phiếu làm mới hợp đồng, công nợ, ca thu ngân,
   đối soát tháng và báo cáo ngày (phieuThuThayDoi). */

export function useDanhSachPhieu(loc: BoLocPhieu, enabled = true) {
  return useQuery({
    queryKey: keys.phieuThu.list(loc),
    queryFn: () => phieuThuApi.danhSach(loc),
    enabled,
  });
}

export function usePhieu(id: string | null) {
  return useQuery({
    queryKey: keys.phieuThu.chiTiet(id ?? ''),
    queryFn: () => phieuThuApi.xem(id as string),
    enabled: Boolean(id),
    staleTime: 0,
  });
}

export function useHopDongConNo(locationId: string | undefined, q: string) {
  return useQuery({
    queryKey: keys.phieuThu.conNo({ locationId, q }),
    queryFn: () => phieuThuApi.hopDongConNo(locationId as string, q || undefined),
    enabled: Boolean(locationId),
    staleTime: 0,
  });
}

/** Số biên nhận kế tiếp + kiểm số đang gõ (`so` nên đã qua debounce). */
export function useSoBienNhan(locationId: string | undefined, so: string) {
  return useQuery({
    queryKey: keys.phieuThu.soBienNhan({ locationId, so }),
    queryFn: () => phieuThuApi.soBienNhan(locationId as string, so || undefined),
    enabled: Boolean(locationId),
    staleTime: 0,
    placeholderData: (truoc) => truoc,
  });
}

export function useDatAnhBill() {
  const qc = useQueryClient();
  const baoLoi = useBaoLoiGhi();
  return useMutation({
    mutationFn: (v: { id: string; anhBill: string }) => phieuThuApi.datAnhBill(v.id, v.anhBill),
    onSuccess: () => invalidateAffected(qc, 'phieuThuThayDoi'),
    onError: baoLoi,
  });
}

export function useLapPhieu() {
  const qc = useQueryClient();
  const baoLoi = useBaoLoiGhi();
  return useMotLuot(
    useMutation({
      mutationFn: (input: LapPhieuInput) => phieuThuApi.lap(input),
      onSuccess: () => invalidateAffected(qc, 'phieuThuThayDoi'),
      onError: baoLoi,
    }),
  );
}

export function useSuaPhieu() {
  const qc = useQueryClient();
  const baoLoi = useBaoLoiGhi();
  return useMutation({
    mutationFn: (v: { id: string; input: SuaPhieuInput }) => phieuThuApi.sua(v.id, v.input),
    onSuccess: () => invalidateAffected(qc, 'phieuThuThayDoi'),
    onError: baoLoi,
  });
}

export function useHuyPhieu() {
  const qc = useQueryClient();
  const baoLoi = useBaoLoiGhi();
  return useMutation({
    mutationFn: (v: { id: string; lyDo: string }) => phieuThuApi.huy(v.id, v.lyDo),
    onSuccess: () => invalidateAffected(qc, 'phieuThuThayDoi'),
    onError: baoLoi,
  });
}

export function useInPhieu() {
  const qc = useQueryClient();
  const baoLoi = useBaoLoiGhi();
  return useMutation({
    mutationFn: (id: string) => phieuThuApi.in(id),
    onSuccess: () => invalidateAffected(qc, 'phieuThuThayDoi'),
    onError: baoLoi,
  });
}

export function useBangThang(locationId: string | undefined, ky: string) {
  return useQuery({
    queryKey: keys.doiSoatThang.bang({ locationId, ky }),
    queryFn: () => phieuThuApi.bangThang(locationId as string, ky),
    enabled: Boolean(locationId),
  });
}

export function useDanhDau(locationId: string | undefined) {
  const qc = useQueryClient();
  const baoLoi = useBaoLoiGhi();
  return useMutation({
    mutationFn: (v: { ids: string[]; ketQua: 'khop' | 'lech' | 'bo'; ghiChu?: string }) =>
      phieuThuApi.danhDau(locationId as string, v.ids, v.ketQua, v.ghiChu),
    onSuccess: () => invalidateAffected(qc, 'doiSoatThangThayDoi'),
    onError: baoLoi,
  });
}

export function useChotThang(locationId: string | undefined) {
  const qc = useQueryClient();
  const baoLoi = useBaoLoiGhi();
  return useMutation({
    mutationFn: (v: { ky: string; ghiChu?: string }) => phieuThuApi.chotThang(locationId as string, v.ky, v.ghiChu),
    onSuccess: () => invalidateAffected(qc, 'doiSoatThangThayDoi'),
    onError: baoLoi,
  });
}
