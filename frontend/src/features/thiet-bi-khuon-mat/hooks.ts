import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { invalidateAffected, keys } from '@/lib/query/keys';
import { khuonMatApi, type LocHoSo } from './api';
import type { DangKyHoSo, DoiTuongKhuonMat, LocSuKien, LuuThietBi } from './types';

export function useThietBi(locationId: string | undefined, doiTuong?: DoiTuongKhuonMat) {
  return useQuery({
    queryKey: keys.thietBiKhuonMat.thietBi(`${locationId ?? 'all'}|${doiTuong ?? ''}`),
    queryFn: () => khuonMatApi.dsThietBi(locationId, doiTuong),
    refetchInterval: 60_000,
  });
}

/** Nhật ký: máy gửi sự kiện liên tục — làm mới mỗi 20 giây khi màn đang mở. */
export function useSuKien(loc: LocSuKien) {
  return useQuery({
    queryKey: keys.thietBiKhuonMat.suKien(loc),
    queryFn: () => khuonMatApi.suKien(loc),
    placeholderData: keepPreviousData,
    refetchInterval: 20_000,
  });
}

export function useNguoiTrenMay(locationId: string | undefined, chiChuaGhep: boolean) {
  return useQuery({
    queryKey: keys.thietBiKhuonMat.nguoi(locationId ?? 'all', chiChuaGhep),
    queryFn: () => khuonMatApi.nguoi(locationId, chiChuaGhep),
  });
}

export function useUngVien(q: string, locationId: string | undefined, doiTuong?: DoiTuongKhuonMat) {
  const tu = q.trim();
  return useQuery({
    queryKey: keys.thietBiKhuonMat.ungVien(tu, `${locationId ?? 'all'}|${doiTuong ?? ''}`),
    queryFn: () => khuonMatApi.ungVien(tu, locationId, doiTuong),
    enabled: tu.length >= 2,
    staleTime: 30_000,
  });
}

export function useLuuThietBi() {
  const qc = useQueryClient();
  const baoLoi = useBaoLoiGhi();
  return useMutation({
    mutationFn: (v: { id?: string; input: LuuThietBi }) =>
      v.id ? khuonMatApi.suaThietBi(v.id, v.input) : khuonMatApi.taoThietBi(v.input),
    onSuccess: () => invalidateAffected(qc, 'khuonMatThayDoi'),
    onError: baoLoi,
  });
}

export function useGhep() {
  const qc = useQueryClient();
  const baoLoi = useBaoLoiGhi();
  return useMutation({
    mutationFn: (v: { thietBiId: string; maNguoiTrenMay: string; khachId?: string; nhanVienId?: string }) =>
      khuonMatApi.ghep(v.thietBiId, { maNguoiTrenMay: v.maNguoiTrenMay, khachId: v.khachId, nhanVienId: v.nhanVienId }),
    onSuccess: () => invalidateAffected(qc, 'khuonMatThayDoi'),
    onError: baoLoi,
  });
}

export function useBoGhep() {
  const qc = useQueryClient();
  const baoLoi = useBaoLoiGhi();
  return useMutation({
    mutationFn: (v: { thietBiId: string; maNguoiTrenMay: string }) => khuonMatApi.boGhep(v.thietBiId, v.maNguoiTrenMay),
    onSuccess: () => invalidateAffected(qc, 'khuonMatThayDoi'),
    onError: baoLoi,
  });
}

export function useXuLyLai() {
  const qc = useQueryClient();
  const baoLoi = useBaoLoiGhi();
  return useMutation({
    mutationFn: (v: { suKienId: string; boQuaCu: boolean }) => khuonMatApi.xuLyLai(v.suKienId, v.boQuaCu),
    onSuccess: () => invalidateAffected(qc, 'khuonMatThayDoi'),
    onError: baoLoi,
  });
}

/** Lệnh đăng ký mặt: làm mới 3 giây/lần khi còn lệnh đang chờ máy, không thì 60 giây. */
export function useDangKy(locationId: string | undefined) {
  return useQuery({
    queryKey: keys.thietBiKhuonMat.dangKy(locationId ?? 'all'),
    queryFn: () => khuonMatApi.dsDangKy(locationId),
    refetchInterval: (q) => (q.state.data?.some((x) => x.trangThai === 'pending' || x.trangThai === 'sent') ? 3_000 : 60_000),
  });
}

/** Hồ sơ khuôn mặt; làm mới 3 giây/lần khi còn lệnh đang chờ máy. */
export function useHoSo(loc: LocHoSo, bat = true) {
  return useQuery({
    queryKey: keys.thietBiKhuonMat.hoSo(loc),
    queryFn: () => khuonMatApi.dsHoSo(loc),
    enabled: bat,
    placeholderData: keepPreviousData,
    refetchInterval: (q) =>
      q.state.data?.some((h) => h.trenMay.some((m) => m.trangThai === 'pending' || m.trangThai === 'sent')) ? 3_000 : 60_000,
  });
}

/** Lỗi do màn tự hiện trong form (không bật toast chung) — form đăng ký báo kết quả từng nơi. */
export function useLuuHoSo() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (v: DangKyHoSo) => khuonMatApi.luuHoSo(v),
    onSuccess: () => invalidateAffected(qc, 'khuonMatThayDoi'),
  });
}

export function useRutDongY() {
  const qc = useQueryClient();
  const baoLoi = useBaoLoiGhi();
  return useMutation({
    mutationFn: (hoSoId: string) => khuonMatApi.rutDongY(hoSoId),
    onSuccess: () => invalidateAffected(qc, 'khuonMatThayDoi'),
    onError: baoLoi,
  });
}

export function useDayHoSo() {
  const qc = useQueryClient();
  const baoLoi = useBaoLoiGhi();
  return useMutation({
    mutationFn: (thietBiId: string) => khuonMatApi.dayHoSo(thietBiId),
    onSuccess: () => invalidateAffected(qc, 'khuonMatThayDoi'),
    onError: baoLoi,
  });
}

export function useHuyDangKy() {
  const qc = useQueryClient();
  const baoLoi = useBaoLoiGhi();
  return useMutation({
    mutationFn: (lenhId: string) => khuonMatApi.huyDangKy(lenhId),
    onSuccess: () => invalidateAffected(qc, 'khuonMatThayDoi'),
    onError: baoLoi,
  });
}
